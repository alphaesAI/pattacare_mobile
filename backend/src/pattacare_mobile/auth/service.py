"""Patient sign-in: one-time codes, activation, sign-in, renewal and sign-out.

See docs/decisions/0004-patient-sign-in-with-medplum-accounts.md.

Activation codes are stored as FHIR Tasks on the patient:
- status `requested`: waiting to be used
- status `in-progress`: being used right now (claimed with optimistic locking)
- status `completed`: used
- status `cancelled`: replaced, expired or too many wrong tries
"""

import contextlib
import logging
from collections.abc import Callable
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from typing import Any

from ..config import Settings
from ..medplum.client import (
    InvalidCredentialsError,
    InvalidTokenError,
    MedplumClient,
    PasswordRejectedError,
    PatientRecord,
    Tokens,
    VersionConflictError,
)
from . import codes
from .limiter import FailureLock

logger = logging.getLogger("pattacare_mobile.auth")

TASK_CODE_SYSTEM = "https://pattacare.com/fhir/CodeSystem/mobile-task"
TASK_CODE = "mobile-app-activation"
CODE_HASH_SYSTEM = "https://pattacare.com/fhir/mobile-activation-code"
FAILED_TRIES_URL = "https://pattacare.com/fhir/StructureDefinition/failed-attempts"


class AuthFailedError(Exception):
    """Wrong MRN, code or password. Deliberately does not say which."""


class AccountLockedError(Exception):
    def __init__(self, seconds: int) -> None:
        super().__init__(f"Locked for {seconds} seconds")
        self.seconds = seconds


class PasswordNotAllowedError(Exception):
    """The new password breaks a rule. The message is safe to show the patient."""


class PatientNotFoundError(Exception):
    """No single active patient has this MRN (staff command only)."""


class NotAPatientError(Exception):
    """The token belongs to a user whose profile is not a Patient."""


@dataclass(frozen=True)
class IssuedCode:
    code: str
    expires_at: datetime


@dataclass(frozen=True)
class SignedInPatient:
    patient_id: str
    name: str
    mrn: str | None


def _failed_tries(task: dict[str, Any]) -> int:
    for ext in task.get("extension") or []:
        if ext.get("url") == FAILED_TRIES_URL:
            return int(ext.get("valueInteger", 0))
    return 0


def _set_failed_tries(task: dict[str, Any], count: int) -> None:
    others = [e for e in task.get("extension") or [] if e.get("url") != FAILED_TRIES_URL]
    task["extension"] = [*others, {"url": FAILED_TRIES_URL, "valueInteger": count}]


def _code_hash(task: dict[str, Any]) -> str | None:
    for ident in task.get("identifier") or []:
        if ident.get("system") == CODE_HASH_SYSTEM:
            return str(ident.get("value"))
    return None


def _expires(task: dict[str, Any]) -> datetime | None:
    end = ((task.get("restriction") or {}).get("period") or {}).get("end")
    return datetime.fromisoformat(end) if end else None


class AuthService:
    def __init__(
        self,
        settings: Settings,
        medplum: MedplumClient,
        *,
        login_lock: FailureLock | None = None,
        now: Callable[[], datetime] = lambda: datetime.now(UTC),
    ) -> None:
        if (
            not settings.medplum_configured
            or settings.mrn_system is None
            or settings.activation_code_key is None
            or settings.medplum_patient_access_policy_id is None
        ):
            raise ValueError("Medplum and sign-in settings are incomplete")
        self._settings = settings
        self._mrn_system = settings.mrn_system
        self._code_key = settings.activation_code_key.get_secret_value()
        self._policy_id = settings.medplum_patient_access_policy_id
        self._medplum = medplum
        self._now = now
        self._lock = login_lock or FailureLock(
            settings.login_max_failures, settings.login_lock_minutes * 60
        )

    # ------------------------------------------------------------ one-time codes (staff)

    async def issue_code(self, mrn: str) -> IssuedCode:
        """Make a new code for the patient. Any earlier unused code stops working."""
        patient = await self._patient(mrn)
        if patient is None:
            raise PatientNotFoundError
        for task in await self._open_tasks(patient, "requested,in-progress"):
            await self._close(task, "cancelled", "Replaced by a new code")

        code = codes.new_code()
        normalized = codes.normalize_code(code) or ""
        now = self._now()
        expires_at = now + timedelta(hours=self._settings.activation_code_ttl_hours)
        await self._medplum.create_task(
            {
                "resourceType": "Task",
                "status": "requested",
                "intent": "order",
                "code": {
                    "coding": [
                        {
                            "system": TASK_CODE_SYSTEM,
                            "code": TASK_CODE,
                            "display": "Mobile app activation code",
                        }
                    ]
                },
                "for": {"reference": f"Patient/{patient.id}"},
                "authoredOn": now.isoformat(),
                "restriction": {"period": {"end": expires_at.isoformat()}},
                "identifier": [
                    {
                        "system": CODE_HASH_SYSTEM,
                        "value": codes.hash_code(normalized, self._code_key),
                    }
                ],
                "extension": [{"url": FAILED_TRIES_URL, "valueInteger": 0}],
            }
        )
        logger.info("Activation code issued")
        return IssuedCode(code=code, expires_at=expires_at)

    # ------------------------------------------------------------ activation (patient)

    async def activate(self, mrn: str, code: str, password: str) -> Tokens:
        """Check the one-time code, set the patient's password, sign in.

        The same path serves the first setup and a forgotten password. The invite creates the
        login (or keeps the one that exists), and `set_password` then always sets the
        password, because Medplum's invite never changes an existing login's password.
        """
        problem = codes.password_problem(password)
        if problem:
            raise PasswordNotAllowedError(problem)
        normalized_mrn = codes.normalize_mrn(mrn)
        normalized_code = codes.normalize_code(code)
        if normalized_mrn is None or normalized_code is None:
            raise AuthFailedError
        patient = await self._medplum.find_patient_by_mrn(self._mrn_system, normalized_mrn)
        if patient is None:
            raise AuthFailedError

        tasks = await self._open_tasks(patient, "requested")
        if not tasks:
            raise AuthFailedError
        task = max(tasks, key=lambda t: str(t.get("authoredOn", "")))
        expires = _expires(task)
        if expires is None or expires <= self._now():
            await self._close(task, "cancelled", "Expired", ignore_conflict=True)
            raise AuthFailedError

        stored = _code_hash(task)
        if stored is None or not codes.codes_match(normalized_code, stored, self._code_key):
            await self._count_wrong_code(task)
            raise AuthFailedError

        # Claim the code so two activations at once cannot both use it.
        task["status"] = "in-progress"
        try:
            task = await self._medplum.update_task(task)
        except VersionConflictError as exc:
            raise AuthFailedError from exc

        email = codes.login_email(patient.id, self._settings.patient_email_domain)
        try:
            await self._medplum.invite_patient(
                patient=patient, email=email, password=password, access_policy_id=self._policy_id
            )
            await self._medplum.set_password(email=email, password=password)
        except PasswordRejectedError as exc:
            await self._reopen(task)
            raise PasswordNotAllowedError(
                "Choose a different password. This one is too common or appeared in a data leak."
            ) from exc
        except Exception:
            await self._reopen(task)
            raise

        await self._close(task, "completed", "Used to set the app password", ignore_conflict=True)
        self._lock.reset(normalized_mrn)
        logger.info("Patient app password set")
        return await self._medplum.login(email, password)

    # ------------------------------------------------------------ sign-in (patient)

    async def login(self, mrn: str, password: str) -> Tokens:
        normalized_mrn = codes.normalize_mrn(mrn)
        if normalized_mrn is None or not password:
            raise AuthFailedError
        locked = self._lock.seconds_locked(normalized_mrn)
        if locked:
            raise AccountLockedError(locked)
        # The login email comes from the Patient record, so find it first. An unknown number gets
        # the same answer as a wrong password, and counts the same, so numbers cannot be probed.
        patient = await self._medplum.find_patient_by_mrn(self._mrn_system, normalized_mrn)
        try:
            if patient is None:
                raise InvalidCredentialsError("No single patient with this MRN")
            email = codes.login_email(patient.id, self._settings.patient_email_domain)
            tokens = await self._medplum.login(email, password)
        except InvalidCredentialsError as exc:
            self._lock.record_failure(normalized_mrn)
            locked = self._lock.seconds_locked(normalized_mrn)
            if locked:
                logger.warning("Sign-in locked after too many wrong passwords")
                raise AccountLockedError(locked) from exc
            raise AuthFailedError from exc
        self._lock.reset(normalized_mrn)
        return tokens

    async def refresh(self, refresh_token: str) -> Tokens:
        try:
            return await self._medplum.refresh(refresh_token)
        except InvalidTokenError as exc:
            raise AuthFailedError from exc

    async def logout(self, access_token: str) -> None:
        # Already signed out or expired: the result is the same.
        with contextlib.suppress(InvalidTokenError):
            await self._medplum.logout(access_token)

    async def me(self, access_token: str) -> SignedInPatient:
        try:
            profile = await self._medplum.me(access_token)
        except InvalidTokenError as exc:
            raise AuthFailedError from exc
        if profile.get("resourceType") != "Patient" or not profile.get("id"):
            raise NotAPatientError
        names = profile.get("name") or [{}]
        name = (
            str(names[0].get("text") or "").strip()
            or " ".join([*(names[0].get("given") or []), str(names[0].get("family") or "")]).strip()
        )
        mrn = next(
            (
                str(i.get("value"))
                for i in profile.get("identifier") or []
                if i.get("system") == self._mrn_system
            ),
            None,
        )
        return SignedInPatient(patient_id=str(profile["id"]), name=name or "Patient", mrn=mrn)

    # ------------------------------------------------------------ helpers

    async def _patient(self, mrn: str) -> PatientRecord | None:
        normalized = codes.normalize_mrn(mrn)
        if normalized is None:
            return None
        return await self._medplum.find_patient_by_mrn(self._mrn_system, normalized)

    async def _open_tasks(self, patient: PatientRecord, statuses: str) -> list[dict[str, Any]]:
        return await self._medplum.search_tasks(
            {
                "patient": f"Patient/{patient.id}",
                "code": f"{TASK_CODE_SYSTEM}|{TASK_CODE}",
                "status": statuses,
                "_count": "20",
            }
        )

    async def _count_wrong_code(self, task: dict[str, Any]) -> None:
        tries = _failed_tries(task) + 1
        _set_failed_tries(task, tries)
        if tries >= self._settings.activation_code_max_attempts:
            task["status"] = "cancelled"
            task["statusReason"] = {"text": "Too many wrong tries"}
            logger.warning("Activation code cancelled after too many wrong tries")
        try:
            await self._medplum.update_task(task)
        except VersionConflictError:
            # Another attempt saved first; re-read so the count is never lost.
            fresh = await self._medplum.search_tasks({"_id": str(task["id"])})
            if fresh and fresh[0].get("status") == "requested":
                await self._count_wrong_code(fresh[0])

    async def _close(
        self, task: dict[str, Any], status: str, reason: str, *, ignore_conflict: bool = False
    ) -> None:
        task["status"] = status
        task["statusReason"] = {"text": reason}
        try:
            await self._medplum.update_task(task)
        except VersionConflictError:
            if not ignore_conflict:
                raise

    async def _reopen(self, task: dict[str, Any]) -> None:
        task["status"] = "requested"
        try:
            await self._medplum.update_task(task)
        except Exception:
            logger.exception("Could not reopen an activation code after a failed activation")
