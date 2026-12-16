"""A stand-in for Medplum, used only in tests. It never talks to a real server.

It answers the calls the backend makes, following Medplum's documented behaviour:
client-credentials tokens, /auth/login with PKCE, the authorization-code and refresh-token
grants, the invite API (which, like Medplum's, never changes the password of an existing
login), /admin/projects/setpassword, Patient and Task search, Task create and update with If-Match,
/auth/me and /oauth2/logout.

With a patient's token it also answers MedicationRequest and MedicationAdministration calls,
and acts like the patient access policy: a patient only ever sees their own records.
"""

import base64
import hashlib
import json
import secrets
from dataclasses import dataclass, field
from datetime import datetime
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
    requests: dict[str, dict[str, Any]] = field(default_factory=dict)  # MedicationRequest
    medications: dict[str, dict[str, Any]] = field(default_factory=dict)  # Medication
    administrations: dict[str, dict[str, Any]] = field(default_factory=dict)
    observations: dict[str, dict[str, Any]] = field(default_factory=dict)
    documents: dict[str, dict[str, Any]] = field(default_factory=dict)  # DocumentReference
    binaries: dict[str, dict[str, Any]] = field(default_factory=dict)  # data, type, belongs to
    users: dict[str, dict[str, str]] = field(default_factory=dict)  # email -> password, patient
    invites: list[dict[str, Any]] = field(default_factory=list)
    password_sets: list[str] = field(default_factory=list)  # emails, in call order
    calls: list[str] = field(default_factory=list)
    down: bool = False
    rate_limited: bool = False
    # False acts like an access policy without the medicine resource types.
    policy_allows_medicines: bool = True
    policy_allows_readings: bool = True
    policy_allows_photos: bool = True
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

    def add_prescription(
        self,
        patient_id: str,
        *,
        name: str = "Paracetamol 500 mg",
        timing: dict[str, Any] | None = None,
        as_needed: bool = False,
        dose: tuple[float, str] | None = (1, "tablet"),
        text: str | None = None,
        status: str = "active",
        extra: dict[str, Any] | None = None,
    ) -> str:
        request_id = f"mr-{len(self.requests) + 1}"
        dosage: dict[str, Any] = {}
        if timing is not None:
            dosage["timing"] = timing
        if as_needed:
            dosage["asNeededBoolean"] = True
        if dose:
            dosage["doseAndRate"] = [{"doseQuantity": {"value": dose[0], "unit": dose[1]}}]
        if text:
            dosage["text"] = text
        self.requests[request_id] = {
            "resourceType": "MedicationRequest",
            "id": request_id,
            "status": status,
            "intent": "order",
            "subject": {"reference": f"Patient/{patient_id}"},
            "medicationCodeableConcept": {"text": name},
            "dosageInstruction": [dosage],
            **(extra or {}),
        }
        return request_id

    def add_clinic_reading(
        self, patient_id: str, code: str, value: float, unit: str, at: str
    ) -> str:
        """A reading entered at the hospital, with no app tag."""
        observation_id = f"obs-{len(self.observations) + 1}"
        self.observations[observation_id] = {
            "resourceType": "Observation",
            "id": observation_id,
            "meta": {"versionId": "1"},
            "status": "final",
            "category": [{"coding": [{"code": "vital-signs"}]}],
            "code": {"coding": [{"system": "http://loinc.org", "code": code}]},
            "subject": {"reference": f"Patient/{patient_id}"},
            "effectiveDateTime": at,
            "valueQuantity": {"value": value, "unit": unit},
        }
        return observation_id

    def answers_for(self, dose_id: str) -> list[dict[str, Any]]:
        """Every dose record ever saved for a dose, including undone ones."""
        return [
            a
            for a in self.administrations.values()
            if any(i.get("value") == dose_id for i in a.get("identifier") or [])
        ]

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
        if method == "GET" and path == "/healthcheck":
            return httpx2.Response(200, json={"ok": True, "postgres": True, "redis": True})
        if method == "POST" and path == "/oauth2/token":
            return self._token(request)
        if method == "POST" and path == "/auth/login":
            return self._login(request)
        if method == "GET" and path == "/auth/me":
            return self._me(request)
        if method == "POST" and path == "/oauth2/logout":
            return self._logout(request)
        if path.startswith("/fhir/R4/Observation") and not self._is_admin(request):
            profile = self._access.get(self._bearer(request))
            if profile is None:
                return outcome(401, "Unauthorized")
            if not self.policy_allows_readings or not profile.startswith("Patient/"):
                return outcome(403, "Forbidden")
            return self._observation_fhir(request, profile)
        if path in ("/fhir/R4/Binary", "/fhir/R4/DocumentReference"):
            profile = self._access.get(self._bearer(request))
            if profile is None:
                return outcome(401, "Unauthorized")
            if not self.policy_allows_photos or not profile.startswith("Patient/"):
                return outcome(403, "Forbidden")
            return self._photo_fhir(request, profile)
        if path.startswith("/fhir/R4/Medication") and not self._is_admin(request):
            profile = self._access.get(self._bearer(request))
            if profile is None:
                return outcome(401, "Unauthorized")
            if not self.policy_allows_medicines or not profile.startswith("Patient/"):
                return outcome(403, "Forbidden")
            return self._patient_fhir(request, profile)
        if not self._is_admin(request):
            return outcome(401, "Unauthorized")
        if method == "POST" and path == f"/admin/projects/{PROJECT_ID}/invite":
            return self._invite(request)
        if method == "POST" and path == "/admin/projects/setpassword":
            return self._set_password(request)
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
        profile = body["membership"]["profile"]["reference"]
        # Medplum's invite only uses the password for a new login. An existing login keeps
        # its old password, and the new one is not even checked
        # (packages/server/src/admin/invite.ts, read 13 December 2026).
        existing = self.users.get(body["email"])
        if existing is None:
            if len(password) < 8:
                return outcome(400, "Password must be at least 8 characters")
            if password in BREACHED_PASSWORDS:
                return outcome(400, "Password found in breach database")
            self.users[body["email"]] = {"password": password, "profile": profile}
        elif existing["profile"] != profile:
            return outcome(409, "User is already a member of this project with a different profile")
        return httpx2.Response(
            200,
            json={
                "resourceType": "ProjectMembership",
                "id": "member-1",
                "profile": {"reference": profile},
            },
        )

    def _set_password(self, request: httpx2.Request) -> httpx2.Response:
        """Like Medplum's project-admin setpassword: no email, and every sign-in of that
        user ends (Medplum revokes all of the user's logins)."""
        body = json.loads(request.content)
        self.password_sets.append(body.get("email", ""))
        user = self.users.get(body.get("email", ""))
        if user is None:
            return outcome(400, "User not found")
        password = body.get("password", "")
        if len(password) < 8:
            return outcome(400, "Password must be at least 8 characters")
        if password in BREACHED_PASSWORDS:
            return outcome(400, "Password found in breach database")
        user["password"] = password
        for store in (self._access, self._refresh):
            for token in [t for t, p in store.items() if p == user["profile"]]:
                del store[token]
        return httpx2.Response(200, json={"resourceType": "OperationOutcome", "issue": []})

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

    # ------------------------------------------------------------------ FHIR with a patient token

    def _patient_fhir(self, request: httpx2.Request, profile: str) -> httpx2.Response:
        method, path = request.method, request.url.path
        if method == "GET" and path == "/fhir/R4/MedicationRequest":
            return self._search_requests(request, profile)
        if method == "GET" and path == "/fhir/R4/MedicationAdministration":
            return self._search_administrations(request, profile)
        if method == "POST" and path == "/fhir/R4/MedicationAdministration":
            return self._create_administration(request, profile)
        if method == "PUT" and path.startswith("/fhir/R4/MedicationAdministration/"):
            return self._update_administration(request, profile, path.rsplit("/", 1)[1])
        return outcome(403, "Forbidden")

    @staticmethod
    def _copy(resource: dict[str, Any]) -> dict[str, Any]:
        return json.loads(json.dumps(resource))  # type: ignore[no-any-return]

    def _search_requests(self, request: httpx2.Request, profile: str) -> httpx2.Response:
        params = request.url.params
        found = [r for r in self.requests.values() if r["subject"]["reference"] == profile]
        if "subject" in params:
            found = [r for r in found if r["subject"]["reference"] == params["subject"]]
        if "status" in params:
            found = [r for r in found if r["status"] in params["status"].split(",")]
        entries: list[dict[str, Any]] = [
            {"resource": self._copy(r), "search": {"mode": "match"}} for r in found
        ]
        if params.get("_include") == "MedicationRequest:medication":
            for r in found:
                reference = (r.get("medicationReference") or {}).get("reference", "")
                medication = self.medications.get(reference.removeprefix("Medication/"))
                if medication:
                    entries.append(
                        {"resource": self._copy(medication), "search": {"mode": "include"}}
                    )
        return httpx2.Response(
            200, json={"resourceType": "Bundle", "type": "searchset", "entry": entries}
        )

    def _matches_identifier(self, record: dict[str, Any], query: str) -> bool:
        system, _, value = query.partition("|")
        return any(
            i.get("system") == system and i.get("value") == value
            for i in record.get("identifier") or []
        )

    def _search_administrations(self, request: httpx2.Request, profile: str) -> httpx2.Response:
        params = request.url.params
        found = [a for a in self.administrations.values() if a["subject"]["reference"] == profile]
        if "subject" in params:
            found = [a for a in found if a["subject"]["reference"] == params["subject"]]
        if "identifier" in params:
            found = [a for a in found if self._matches_identifier(a, params["identifier"])]
        if "status" in params:
            found = [a for a in found if a["status"] in params["status"].split(",")]
        for condition in params.get_list("effective-time"):
            prefix, bound = condition[:2], datetime.fromisoformat(condition[2:])
            found = [
                a
                for a in found
                if (
                    datetime.fromisoformat(a["effectiveDateTime"]) >= bound
                    if prefix == "ge"
                    else datetime.fromisoformat(a["effectiveDateTime"]) < bound
                )
            ]
        return bundle([self._copy(a) for a in found])

    def _create_administration(self, request: httpx2.Request, profile: str) -> httpx2.Response:
        record = json.loads(request.content)
        if record.get("subject", {}).get("reference") != profile:
            return outcome(403, "Forbidden")
        condition = request.headers.get("if-none-exist", "")
        if condition.startswith("identifier="):
            existing = [
                a
                for a in self.administrations.values()
                if self._matches_identifier(a, condition.removeprefix("identifier="))
            ]
            if existing:
                return httpx2.Response(200, json=self._copy(existing[0]))
        record["id"] = f"ma-{len(self.administrations) + 1}"
        record["meta"] = {"versionId": "1"}
        self.administrations[record["id"]] = record
        return httpx2.Response(201, json=self._copy(record))

    def _update_administration(
        self, request: httpx2.Request, profile: str, record_id: str
    ) -> httpx2.Response:
        current = self.administrations.get(record_id)
        if current is None or current["subject"]["reference"] != profile:
            return outcome(404, "Not found")
        version = current["meta"]["versionId"]
        if request.headers.get("if-match") not in (None, f'W/"{version}"'):
            return outcome(412, "Version mismatch")
        record = json.loads(request.content)
        if record.get("subject", {}).get("reference") != profile:
            return outcome(403, "Forbidden")
        record["meta"] = {"versionId": str(int(version) + 1)}
        self.administrations[record_id] = record
        return httpx2.Response(200, json=self._copy(record))

    # ------------------------------------------------------------------ Observations, patient token

    def _observation_fhir(self, request: httpx2.Request, profile: str) -> httpx2.Response:
        method, path = request.method, request.url.path
        if method == "GET" and path == "/fhir/R4/Observation":
            return self._search_observations(request, profile)
        if method == "POST" and path == "/fhir/R4/Observation":
            return self._create_observation(request, profile)
        record_id = path.rsplit("/", 1)[1]
        current = self.observations.get(record_id)
        if current is None:
            return outcome(404, "Not found")
        if current["subject"]["reference"] != profile:
            return outcome(403, "Forbidden")  # Medplum's access policy hides other patients
        if method == "GET":
            return httpx2.Response(200, json=self._copy(current))
        if method == "PUT":
            version = current["meta"]["versionId"]
            if request.headers.get("if-match") not in (None, f'W/"{version}"'):
                return outcome(412, "Version mismatch")
            record = json.loads(request.content)
            if record.get("subject", {}).get("reference") != profile:
                return outcome(403, "Forbidden")
            record["meta"] = {**record.get("meta", {}), "versionId": str(int(version) + 1)}
            self.observations[record_id] = record
            return httpx2.Response(200, json=self._copy(record))
        return outcome(405, "Method not allowed")

    def _search_observations(self, request: httpx2.Request, profile: str) -> httpx2.Response:
        params = request.url.params
        found = [o for o in self.observations.values() if o["subject"]["reference"] == profile]
        if "subject" in params:
            found = [o for o in found if o["subject"]["reference"] == params["subject"]]
        if "identifier" in params:
            found = [o for o in found if self._matches_identifier(o, params["identifier"])]
        if "category" in params:
            found = [
                o
                for o in found
                if any(
                    c.get("code") == params["category"]
                    for cat in o.get("category") or []
                    for c in cat.get("coding") or []
                )
            ]
        if "code" in params:
            wanted = {v.partition("|")[2] for v in params["code"].split(",")}
            found = [o for o in found if any(c.get("code") in wanted for c in o["code"]["coding"])]
        for condition in params.get_list("date"):
            bound = datetime.fromisoformat(condition[2:])
            found = [o for o in found if datetime.fromisoformat(o["effectiveDateTime"]) >= bound]
        found.sort(key=lambda o: o["effectiveDateTime"], reverse=params.get("_sort") == "-date")
        return bundle([self._copy(o) for o in found])

    def _create_observation(self, request: httpx2.Request, profile: str) -> httpx2.Response:
        record = json.loads(request.content)
        if record.get("subject", {}).get("reference") != profile:
            return outcome(403, "Forbidden")
        condition = request.headers.get("if-none-exist", "")
        if condition.startswith("identifier="):
            existing = [
                o
                for o in self.observations.values()
                if o["subject"]["reference"] == profile
                and self._matches_identifier(o, condition.removeprefix("identifier="))
            ]
            if existing:
                return httpx2.Response(200, json=self._copy(existing[0]))
        record["id"] = f"obs-{len(self.observations) + 1}"
        record["meta"] = {**record.get("meta", {}), "versionId": "1"}
        self.observations[record["id"]] = record
        return httpx2.Response(201, json=self._copy(record))

    # ------------------------------------------------------------------ Photos, patient token

    def _photo_fhir(self, request: httpx2.Request, profile: str) -> httpx2.Response:
        if request.method == "POST" and request.url.path == "/fhir/R4/Binary":
            binary_id = f"bin-{len(self.binaries) + 1}"
            self.binaries[binary_id] = {
                "data": request.content,
                "type": request.headers.get("content-type"),
                "belongs_to": request.headers.get("x-security-context"),
            }
            return httpx2.Response(201, json={"resourceType": "Binary", "id": binary_id})
        params = request.url.params
        own = [d for d in self.documents.values() if d["subject"]["reference"] == profile]
        if request.method == "GET":
            code = params["type"].partition("|")[2]
            since = datetime.fromisoformat(params["date"].removeprefix("ge"))
            return bundle(
                [
                    self._copy(d)
                    for d in own
                    if d["subject"]["reference"] == params["subject"]
                    and d["type"]["coding"][0]["code"] == code
                    and datetime.fromisoformat(d["date"]) >= since
                ]
            )
        record = json.loads(request.content)
        if record.get("subject", {}).get("reference") != profile:
            return outcome(403, "Forbidden")
        wanted = request.headers.get("if-none-exist", "").removeprefix("identifier=")
        for document in own:
            if self._matches_identifier(document, wanted):
                return httpx2.Response(200, json=self._copy(document))
        record["id"] = f"doc-{len(self.documents) + 1}"
        self.documents[record["id"]] = record
        return httpx2.Response(201, json=self._copy(record))
