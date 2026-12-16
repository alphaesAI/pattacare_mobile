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

from ..client_address import client_address_var

logger = logging.getLogger("pattacare_mobile.medplum")

FHIR = "fhir/R4/"
READY_TIMEOUT_SECONDS = 3.0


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


class AccessDeniedError(MedplumError):
    """Medplum's access policy refused a patient's request."""


@dataclass(frozen=True)
class Tokens:
    access_token: str
    refresh_token: str
    expires_in: int


@dataclass(frozen=True)
class SearchResult:
    matches: list[dict[str, Any]]
    included: list[dict[str, Any]]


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

    async def _send(
        self, method: str, url: str, *, for_patient: bool = True, **kwargs: Any
    ) -> httpx2.Response:
        """Calls for a patient carry the phone's address, so Medplum counts sign-ins per phone
        and not all patients together. The backend's own calls do not."""
        address = client_address_var.get()
        if for_patient and address:
            kwargs["headers"] = {**(kwargs.get("headers") or {}), "X-Forwarded-For": address}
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
                    for_patient=False,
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
        return await self._send(method, url, for_patient=False, headers=headers, **kwargs)

    async def is_ready(self) -> bool:
        """Medplum's own health check: it answers, and so do its database and cache."""
        try:
            response = await self._send(
                "GET", "healthcheck", for_patient=False, timeout=READY_TIMEOUT_SECONDS
            )
        except MedplumError:
            return False
        return response.status_code == 200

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

    async def set_password(self, *, email: str, password: str) -> None:
        """Set a new password for an existing login in this project. Sends no email.

        Medplum's invite never changes the password of a login that already exists, so this
        is what makes a new code work for a patient who forgot their password. Medplum also
        refuses passwords found in data leaks here, and ends all of that user's other
        sign-ins. Needs a project admin client (`/admin/projects/setpassword`).
        """
        response = await self._admin(
            "POST", "admin/projects/setpassword", json={"email": email, "password": password}
        )
        if response.status_code == 400 and "password" in _outcome_text(response):
            raise PasswordRejectedError("Medplum refused the password", 400)
        self._expect(response, 200)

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

    # ---------------------------------------------------------------- patient FHIR calls

    async def _as_patient(
        self, access_token: str, method: str, url: str, **kwargs: Any
    ) -> httpx2.Response:
        headers = {
            **(kwargs.pop("headers", None) or {}),
            "Authorization": f"Bearer {access_token}",
        }
        response = await self._send(method, url, headers=headers, **kwargs)
        if response.status_code == 401:
            raise InvalidTokenError("Access token refused", 401)
        if response.status_code == 403:
            logger.warning("Medplum refused a patient request; check the patient access policy")
            raise AccessDeniedError("Access policy refused the request", 403)
        return response

    async def search(
        self, access_token: str, resource_type: str, params: list[tuple[str, str]]
    ) -> SearchResult:
        """Search with the patient's token. Only the first page is read."""
        response = await self._as_patient(access_token, "GET", FHIR + resource_type, params=params)
        bundle = self._expect(response, 200)
        if any(link.get("relation") == "next" for link in bundle.get("link") or []):
            logger.warning("Search had more than one page; only the first page was used")
        matches: list[dict[str, Any]] = []
        included: list[dict[str, Any]] = []
        for entry in bundle.get("entry") or []:
            resource = entry.get("resource")
            if isinstance(resource, dict):
                mode = (entry.get("search") or {}).get("mode")
                (included if mode == "include" else matches).append(resource)
        return SearchResult(matches, included)

    async def create(
        self, access_token: str, resource: dict[str, Any], *, if_none_exist: str | None = None
    ) -> tuple[dict[str, Any], bool]:
        """Create with the patient's token. Returns the resource and whether it is new. With
        `if_none_exist`, Medplum returns the existing resource instead of creating a second one
        (FHIR conditional create)."""
        headers = {"If-None-Exist": if_none_exist} if if_none_exist else {}
        response = await self._as_patient(
            access_token,
            "POST",
            FHIR + quote(str(resource["resourceType"]), safe=""),
            json=resource,
            headers=headers,
        )
        return self._expect(response, 200, 201), response.status_code == 201

    async def create_binary(
        self, access_token: str, data: bytes, content_type: str, belongs_to: str
    ) -> str:
        """Save a file with the patient's token and return its address for an Attachment. Medplum
        then shows the file only to those who may see `belongs_to`."""
        response = await self._as_patient(
            access_token,
            "POST",
            FHIR + "Binary",
            content=data,
            headers={"Content-Type": content_type, "X-Security-Context": belongs_to},
        )
        return f"Binary/{self._expect(response, 200, 201)['id']}"

    async def read(
        self, access_token: str, resource_type: str, resource_id: str
    ) -> dict[str, Any] | None:
        """One resource by ID with the patient's token, or None if it is not there."""
        url = FHIR + "/".join(quote(part, safe="") for part in (resource_type, resource_id))
        try:
            response = await self._as_patient(access_token, "GET", url)
        except AccessDeniedError:
            return None  # another patient's record looks the same as a missing one
        if response.status_code in (404, 410):
            return None
        return self._expect(response, 200)

    async def update(self, access_token: str, resource: dict[str, Any]) -> dict[str, Any]:
        """Save with the patient's token, only if nobody changed it since it was read."""
        version = (resource.get("meta") or {}).get("versionId")
        headers = {"If-Match": f'W/"{version}"'} if version else {}
        url = FHIR + "/".join(
            quote(str(part), safe="") for part in (resource["resourceType"], resource["id"])
        )
        response = await self._as_patient(access_token, "PUT", url, json=resource, headers=headers)
        if response.status_code in (409, 412):
            raise VersionConflictError("Resource changed since it was read", response.status_code)
        return self._expect(response, 200)
