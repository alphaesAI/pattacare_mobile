"""The only code that talks to Medplum.

Two kinds of calls:
- **Admin calls** use the backend's own ClientApplication (client credentials). They look up
  patients, manage activation-code Tasks and create patient logins.
- **Patient calls** use the patient's own token, so Medplum applies the patient access policy.

Error messages never contain MRNs, names or other patient details.
"""

import asyncio
import base64
import hashlib
import logging
import secrets
import time
from dataclasses import dataclass
from typing import Any
from urllib.parse import quote

import httpx2

logger = logging.getLogger("pattacare_mobile.medplum")

FHIR = "fhir/R4/"


class MedplumError(Exception):
    """Medplum answered with an unexpected error, or could not be reached."""

    def __init__(self, message: str, status_code: int | None = None) -> None:
        super().__init__(message)
        self.status_code = status_code


class MedplumUnavailableError(MedplumError):
    """Medplum could not be reached, timed out, or is rate limiting us."""


class InvalidCredentialsError(MedplumError):
    """Medplum refused the email and password."""


class InvalidTokenError(MedplumError):
    """Medplum refused a patient's access or refresh token."""


class PasswordRejectedError(MedplumError):
    """Medplum refused the new password (too short, or found in a data breach)."""


class VersionConflictError(MedplumError):
    """The resource changed since it was read (optimistic locking)."""


@dataclass(frozen=True)
class Tokens:
    access_token: str
    refresh_token: str
    expires_in: int


@dataclass(frozen=True)
class PatientRecord:
    id: str
    first_name: str
    last_name: str


def _outcome_text(response: httpx2.Response) -> str:
    """Medplum's OperationOutcome message, for matching only. Never logged."""
    try:
        body = response.json()
    except ValueError:
        return ""
    issues = body.get("issue") if isinstance(body, dict) else None
    if not isinstance(issues, list):
        return ""
    return " ".join(str((i.get("details") or {}).get("text", "")) for i in issues).lower()


def _pkce_pair() -> tuple[str, str]:
    verifier = secrets.token_urlsafe(48)
    digest = hashlib.sha256(verifier.encode("ascii")).digest()
    challenge = base64.urlsafe_b64encode(digest).rstrip(b"=").decode("ascii")
    return verifier, challenge


def _names(patient: dict[str, Any]) -> tuple[str, str]:
    names = patient.get("name") or [{}]
    official = next((n for n in names if n.get("use") == "official"), names[0])
    given = " ".join(official.get("given") or []).strip()
    family = str(official.get("family") or "").strip()
    return given or "Patient", family or "-"


class MedplumClient:
    def __init__(
        self,
        *,
        base_url: str,
        project_id: str,
        patient_client_id: str,
        admin_client_id: str,
        admin_client_secret: str,
        timeout_seconds: float = 10.0,
        transport: httpx2.AsyncBaseTransport | None = None,
    ) -> None:
        self._project_id = project_id
        self._patient_client_id = patient_client_id
        self._admin_client_id = admin_client_id
        self._admin_client_secret = admin_client_secret
        self._http = httpx2.AsyncClient(
            base_url=base_url.rstrip("/") + "/",
            timeout=timeout_seconds,
            transport=transport,
            follow_redirects=False,
        )
        self._admin_token: str | None = None
        self._admin_token_expires = 0.0
        self._admin_lock = asyncio.Lock()

    async def aclose(self) -> None:
        await self._http.aclose()

    # ---------------------------------------------------------------- plumbing

    async def _send(self, method: str, url: str, **kwargs: Any) -> httpx2.Response:
        try:
            response = await self._http.request(method, url, **kwargs)
        except httpx2.HTTPError as exc:
            raise MedplumUnavailableError(f"Medplum not reachable: {type(exc).__name__}") from exc
        if response.status_code == 429 or response.status_code >= 500:
            raise MedplumUnavailableError("Medplum busy or failing", response.status_code)
        return response

    @staticmethod
    def _expect(response: httpx2.Response, *ok: int) -> dict[str, Any]:
        if response.status_code not in ok:
            raise MedplumError("Unexpected Medplum response", response.status_code)
        body = response.json() if response.content else {}
        return body if isinstance(body, dict) else {}

    async def _admin_headers(self) -> dict[str, str]:
        async with self._admin_lock:
            if self._admin_token is None or time.monotonic() >= self._admin_token_expires:
                response = await self._send(
                    "POST",
                    "oauth2/token",
                    data={
                        "grant_type": "client_credentials",
                        "client_id": self._admin_client_id,
                        "client_secret": self._admin_client_secret,
                    },
                )
                body = self._expect(response, 200)
                self._admin_token = str(body["access_token"])
                # Renew a minute early so a token never expires mid-request.
                lifetime = int(body.get("expires_in", 3600))
                self._admin_token_expires = time.monotonic() + max(lifetime - 60, 30)
            return {"Authorization": f"Bearer {self._admin_token}"}

    async def _admin(self, method: str, url: str, **kwargs: Any) -> httpx2.Response:
        headers = {**(kwargs.pop("headers", None) or {}), **await self._admin_headers()}
        return await self._send(method, url, headers=headers, **kwargs)

    # ---------------------------------------------------------------- patients

    async def find_patient_by_mrn(self, mrn_system: str, mrn: str) -> PatientRecord | None:
        """The one active Patient with this MRN, or None if there is none or more than one."""
        response = await self._admin(
            "GET",
            FHIR + "Patient",
            params={"identifier": f"{mrn_system}|{mrn}", "_count": "2"},
        )
        bundle = self._expect(response, 200)
        patients = [
            e["resource"]
            for e in bundle.get("entry") or []
            if e.get("resource", {}).get("active", True) is not False
        ]
        if len(patients) != 1:
            if len(patients) > 1:
                logger.warning("More than one Patient has the same MRN; refusing to choose")
            return None
        first, last = _names(patients[0])
        return PatientRecord(id=str(patients[0]["id"]), first_name=first, last_name=last)

    # ---------------------------------------------------------------- tasks (activation codes)

    async def search_tasks(self, params: dict[str, str]) -> list[dict[str, Any]]:
        response = await self._admin("GET", FHIR + "Task", params=params)
        bundle = self._expect(response, 200)
        return [e["resource"] for e in bundle.get("entry") or [] if "resource" in e]

    async def create_task(self, task: dict[str, Any]) -> dict[str, Any]:
        response = await self._admin("POST", FHIR + "Task", json=task)
        return self._expect(response, 201)

    async def update_task(self, task: dict[str, Any]) -> dict[str, Any]:
        """Save a Task only if nobody changed it since it was read (If-Match on its version)."""
        version = (task.get("meta") or {}).get("versionId")
        headers = {"If-Match": f'W/"{version}"'} if version else {}
        response = await self._admin(
            "PUT", FHIR + f"Task/{quote(str(task['id']), safe='')}", json=task, headers=headers
        )
        if response.status_code in (409, 412):
            raise VersionConflictError("Task changed since it was read", response.status_code)
        return self._expect(response, 200)

    # ---------------------------------------------------------------- logins

    async def invite_patient(
        self,
        *,
        patient: PatientRecord,
        email: str,
        password: str,
        access_policy_id: str,
    ) -> None:
        """Create or update the patient's login with the password they chose. Sends no email."""
        response = await self._admin(
            "POST",
            f"admin/projects/{quote(self._project_id, safe='')}/invite",
            json={
                "resourceType": "Patient",
                "firstName": patient.first_name,
                "lastName": patient.last_name,
                "email": email,
                "password": password,
                "sendEmail": False,
                "upsert": True,
                "membership": {
                    "profile": {"reference": f"Patient/{patient.id}"},
                    "access": [
                        {
                            "policy": {"reference": f"AccessPolicy/{access_policy_id}"},
                            "parameter": [
                                {
                                    "name": "patient",
                                    "valueReference": {"reference": f"Patient/{patient.id}"},
                                }
                            ],
                        }
                    ],
                },
            },
        )
        if response.status_code == 400 and "password" in _outcome_text(response):
            raise PasswordRejectedError("Medplum refused the password", 400)
        self._expect(response, 200, 201)

    async def login(self, email: str, password: str) -> Tokens:
        """Sign a patient in: /auth/login with PKCE, then exchange the code for tokens."""
        verifier, challenge = _pkce_pair()
        response = await self._send(
            "POST",
            "auth/login",
            json={
                "email": email,
                "password": password,
                "projectId": self._project_id,
                "clientId": self._patient_client_id,
                "scope": "openid offline",
                "codeChallenge": challenge,
                "codeChallengeMethod": "S256",
            },
        )
        if response.status_code in (400, 401, 403):
            raise InvalidCredentialsError("Email or password refused", response.status_code)
        body = self._expect(response, 200)
        code = body.get("code")
        if not code:
            # More than one membership, or a further step such as MFA: not supported for patients.
            raise MedplumError("Login needs a step this backend does not support")
        return await self._token(
            {
                "grant_type": "authorization_code",
                "code": str(code),
                "code_verifier": verifier,
                "client_id": self._patient_client_id,
            }
        )

    async def refresh(self, refresh_token: str) -> Tokens:
        return await self._token(
            {
                "grant_type": "refresh_token",
                "refresh_token": refresh_token,
                "client_id": self._patient_client_id,
            }
        )

    async def _token(self, form: dict[str, str]) -> Tokens:
        response = await self._send("POST", "oauth2/token", data=form)
        if response.status_code in (400, 401):
            raise InvalidTokenError("Token request refused", response.status_code)
        body = self._expect(response, 200)
        return Tokens(
            access_token=str(body["access_token"]),
            refresh_token=str(body.get("refresh_token") or form.get("refresh_token") or ""),
            expires_in=int(body.get("expires_in", 3600)),
        )

    async def me(self, access_token: str) -> dict[str, Any]:
        """The signed-in user's profile resource, read with the patient's own token."""
        response = await self._send(
            "GET", "auth/me", headers={"Authorization": f"Bearer {access_token}"}
        )
        if response.status_code in (401, 403):
            raise InvalidTokenError("Access token refused", response.status_code)
        body = self._expect(response, 200)
        profile = body.get("profile")
        return profile if isinstance(profile, dict) else {}

    async def logout(self, access_token: str) -> None:
        response = await self._send(
            "POST", "oauth2/logout", headers={"Authorization": f"Bearer {access_token}"}
        )
        if response.status_code in (401, 403):
            raise InvalidTokenError("Access token refused", response.status_code)
        self._expect(response, 200, 204)
