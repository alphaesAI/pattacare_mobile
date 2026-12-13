"""A stand-in for Medplum, used only in tests. It never talks to a real server.

It answers the calls the backend makes, following Medplum's documented behaviour:
client-credentials tokens, /auth/login with PKCE, the authorization-code and refresh-token
grants, the invite API, Patient and Task search, Task create and update with If-Match,
/auth/me and /oauth2/logout.
"""

import base64
import hashlib
import json
import secrets
from dataclasses import dataclass, field
from typing import Any
from urllib.parse import parse_qs

import httpx2

ADMIN_CLIENT_ID = "admin-client"
ADMIN_CLIENT_SECRET = "admin-secret-for-tests"
PATIENT_CLIENT_ID = "patient-app-client"
PROJECT_ID = "project-1"
MRN_SYSTEM = "http://test-hospital.example/mrn"
BREACHED_PASSWORDS = frozenset({"password123", "qwertyuiop"})


def outcome(status: int, text: str) -> httpx2.Response:
    return httpx2.Response(
        status,
        json={
            "resourceType": "OperationOutcome",
            "issue": [{"severity": "error", "code": "invalid", "details": {"text": text}}],
        },
    )


def bundle(resources: list[dict[str, Any]]) -> httpx2.Response:
    return httpx2.Response(
        200,
        json={
            "resourceType": "Bundle",
            "type": "searchset",
            "entry": [{"resource": r} for r in resources],
        },
    )


@dataclass
class FakeMedplum:
    patients: dict[str, dict[str, Any]] = field(default_factory=dict)
    tasks: dict[str, dict[str, Any]] = field(default_factory=dict)
    users: dict[str, dict[str, str]] = field(default_factory=dict)  # email -> password, patient
    invites: list[dict[str, Any]] = field(default_factory=list)
    calls: list[str] = field(default_factory=list)
    down: bool = False
    rate_limited: bool = False
    _admin_tokens: set[str] = field(default_factory=set)
    _access: dict[str, str] = field(default_factory=dict)  # access token -> profile reference
    _refresh: dict[str, str] = field(default_factory=dict)  # refresh token -> profile reference
    _codes: dict[str, tuple[str, str]] = field(default_factory=dict)  # code -> profile, challenge

    # ------------------------------------------------------------------ test helpers

    def add_patient(self, mrn: str, given: str = "Ravi", family: str = "Kumar") -> str:
        patient_id = f"pat-{len(self.patients) + 1}"
        self.patients[patient_id] = {
            "resourceType": "Patient",
            "id": patient_id,
            "active": True,
            "identifier": [{"system": MRN_SYSTEM, "value": mrn}],
            "name": [{"given": [given], "family": family}],
        }
        return patient_id

    def token_for(self, profile_reference: str) -> str:
        token = secrets.token_hex(8)
        self._access[token] = profile_reference
        return token

    def transport(self) -> httpx2.MockTransport:
        return httpx2.MockTransport(self.handle)

    # ------------------------------------------------------------------ routing

    def handle(self, request: httpx2.Request) -> httpx2.Response:
        path = request.url.path
        self.calls.append(f"{request.method} {path}")
        if self.down:
            raise httpx2.ConnectError("Medplum is down", request=request)
        if self.rate_limited:
            return outcome(429, "Too many requests")
        method = request.method
        if method == "POST" and path == "/oauth2/token":
            return self._token(request)
        if method == "POST" and path == "/auth/login":
            return self._login(request)
        if method == "GET" and path == "/auth/me":
            return self._me(request)
        if method == "POST" and path == "/oauth2/logout":
            return self._logout(request)
        if not self._is_admin(request):
            return outcome(401, "Unauthorized")
        if method == "POST" and path == f"/admin/projects/{PROJECT_ID}/invite":
            return self._invite(request)
        if method == "GET" and path == "/fhir/R4/Patient":
            return self._search_patients(request)
        if method == "GET" and path == "/fhir/R4/Task":
            return self._search_tasks(request)
        if method == "POST" and path == "/fhir/R4/Task":
            return self._create_task(request)
        if method == "PUT" and path.startswith("/fhir/R4/Task/"):
            return self._update_task(request, path.rsplit("/", 1)[1])
        return outcome(404, "Not found")

    # ------------------------------------------------------------------ auth

    def _bearer(self, request: httpx2.Request) -> str:
        scheme, _, token = request.headers.get("authorization", "").partition(" ")
        return token if scheme == "Bearer" else ""

    def _is_admin(self, request: httpx2.Request) -> bool:
        return self._bearer(request) in self._admin_tokens

    def _issue(self, profile: str) -> httpx2.Response:
        access, refresh = secrets.token_hex(8), secrets.token_hex(8)
        self._access[access] = profile
        self._refresh[refresh] = profile
        return httpx2.Response(
            200,
            json={
                "access_token": access,
                "refresh_token": refresh,
                "id_token": "id-token",
                "token_type": "Bearer",
                "expires_in": 3600,
            },
        )

    def _token(self, request: httpx2.Request) -> httpx2.Response:
        form = {k: v[0] for k, v in parse_qs(request.content.decode()).items()}
        grant = form.get("grant_type")
        if grant == "client_credentials":
            if (form.get("client_id"), form.get("client_secret")) != (
                ADMIN_CLIENT_ID,
                ADMIN_CLIENT_SECRET,
            ):
                return outcome(400, "Invalid client")
            token = secrets.token_hex(8)
            self._admin_tokens.add(token)
            return httpx2.Response(200, json={"access_token": token, "expires_in": 3600})
        if grant == "authorization_code":
            entry = self._codes.pop(form.get("code", ""), None)
            if entry is None or form.get("client_id") != PATIENT_CLIENT_ID:
                return outcome(400, "Invalid code")
            profile, challenge = entry
            digest = hashlib.sha256(form.get("code_verifier", "").encode()).digest()
            if base64.urlsafe_b64encode(digest).rstrip(b"=").decode() != challenge:
                return outcome(400, "Invalid code verifier")
            return self._issue(profile)
        if grant == "refresh_token":
            profile = self._refresh.pop(form.get("refresh_token", ""), None)  # rotates
            if profile is None:
                return outcome(400, "Invalid refresh token")
            return self._issue(profile)
        return outcome(400, "Unsupported grant type")

    def _login(self, request: httpx2.Request) -> httpx2.Response:
        body = json.loads(request.content)
        user = self.users.get(body.get("email", ""))
        if (
            body.get("projectId") != PROJECT_ID
            or body.get("clientId") != PATIENT_CLIENT_ID
            or body.get("codeChallengeMethod") != "S256"
            or not body.get("codeChallenge")
        ):
            return outcome(400, "Invalid request")
        if user is None or user["password"] != body.get("password"):
            return outcome(400, "Email or password is invalid")
        code = secrets.token_hex(8)
        self._codes[code] = (user["profile"], body["codeChallenge"])
        return httpx2.Response(200, json={"login": "login-1", "code": code})

    def _me(self, request: httpx2.Request) -> httpx2.Response:
        profile = self._access.get(self._bearer(request))
        if profile is None:
            return outcome(401, "Unauthorized")
        kind, _, ident = profile.partition("/")
        resource = (
            self.patients.get(ident)
            if kind == "Patient"
            else {"resourceType": kind, "id": ident, "name": [{"text": "Nurse"}]}
        )
        return httpx2.Response(200, json={"profile": resource})

    def _logout(self, request: httpx2.Request) -> httpx2.Response:
        token = self._bearer(request)
        profile = self._access.pop(token, None)
        if profile is None:
            return outcome(401, "Unauthorized")
        for refresh in [r for r, p in self._refresh.items() if p == profile]:
            del self._refresh[refresh]
        return httpx2.Response(200, json={"ok": True})

    def _invite(self, request: httpx2.Request) -> httpx2.Response:
        body = json.loads(request.content)
        self.invites.append(body)
        password = body.get("password", "")
        if len(password) < 8:
            return outcome(400, "Password must be at least 8 characters")
        if password in BREACHED_PASSWORDS:
            return outcome(400, "Password found in breach database")
        profile = body["membership"]["profile"]["reference"]
        self.users[body["email"]] = {"password": password, "profile": profile}
        return httpx2.Response(
            200,
            json={
                "resourceType": "ProjectMembership",
                "id": "member-1",
                "profile": {"reference": profile},
            },
        )

    # ------------------------------------------------------------------ FHIR

    def _search_patients(self, request: httpx2.Request) -> httpx2.Response:
        system, _, value = request.url.params.get("identifier", "").partition("|")
        found = [
            p
            for p in self.patients.values()
            if any(i["system"] == system and i["value"] == value for i in p["identifier"])
        ]
        return bundle(found)

    def _search_tasks(self, request: httpx2.Request) -> httpx2.Response:
        params = request.url.params
        found = list(self.tasks.values())
        if "_id" in params:
            found = [t for t in found if t["id"] == params["_id"]]
        if "patient" in params:
            found = [t for t in found if t["for"]["reference"] == params["patient"]]
        if "status" in params:
            found = [t for t in found if t["status"] in params["status"].split(",")]
        if "code" in params:
            system, _, code = params["code"].partition("|")
            found = [
                t
                for t in found
                if any(c["system"] == system and c["code"] == code for c in t["code"]["coding"])
            ]
        return bundle([json.loads(json.dumps(t)) for t in found])

    def _create_task(self, request: httpx2.Request) -> httpx2.Response:
        task = json.loads(request.content)
        task["id"] = f"task-{len(self.tasks) + 1}"
        task["meta"] = {"versionId": "1"}
        self.tasks[task["id"]] = task
        return httpx2.Response(201, json=task)

    def _update_task(self, request: httpx2.Request, task_id: str) -> httpx2.Response:
        current = self.tasks.get(task_id)
        if current is None:
            return outcome(404, "Not found")
        version = current["meta"]["versionId"]
        if request.headers.get("if-match") not in (None, f'W/"{version}"'):
            return outcome(412, "Version mismatch")
        task = json.loads(request.content)
        task["meta"] = {"versionId": str(int(version) + 1)}
        self.tasks[task_id] = task
        return httpx2.Response(200, json=task)
