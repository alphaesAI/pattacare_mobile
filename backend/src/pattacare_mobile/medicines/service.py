"""Medicines for the signed-in patient: prescriptions, today's doses, taken or skipped, undo.

Every Medplum call uses the patient's own token, so Medplum's patient access policy applies.

A dose answer is a FHIR MedicationAdministration:
- `completed` = taken, `not-done` = skipped (with an optional reason)
- identifier = the dose ID, so the same dose is never recorded twice (conditional create)
- `entered-in-error` = undone; its identifier moves to a separate system so the dose can be
  answered again

Missed is never stored: it is a dose with no answer some time after it was due.

An answer given without internet arrives later. The app then says when the patient answered, and
that time is recorded and decides which day's doses it can be for.
"""

import logging
from collections.abc import Callable
from dataclasses import dataclass
from datetime import UTC, date, datetime, timedelta
from enum import StrEnum
from typing import Any

from ..auth.service import AuthService
from ..config import Settings
from ..medplum.client import MedplumClient
from .schedule import Medicine, ScheduledDose, doses_on, medicine_from, parse_datetime

logger = logging.getLogger("pattacare_mobile.medicines")

DOSE_SYSTEM = "https://pattacare.com/fhir/medication-dose"
UNDONE_DOSE_SYSTEM = "https://pattacare.com/fhir/medication-dose-undone"
SCHEDULED_TIME_URL = "https://pattacare.com/fhir/StructureDefinition/scheduled-dose-time"
SKIP_REASON_SYSTEM = "https://pattacare.com/fhir/CodeSystem/dose-skip-reason"


class SkipReason(StrEnum):
    UNWELL = "unwell"
    FORGOT = "forgot"
    RAN_OUT = "ran_out"
    DOCTOR_STOPPED = "doctor_stopped"
    OTHER = "other"


SKIP_REASON_TEXT = {
    SkipReason.UNWELL: "Felt unwell",
    SkipReason.FORGOT: "Forgot",
    SkipReason.RAN_OUT: "Ran out",
    SkipReason.DOCTOR_STOPPED: "Doctor told me to stop",
    SkipReason.OTHER: "Other",
}


class Answer(StrEnum):
    TAKEN = "taken"
    SKIPPED = "skipped"


class DoseStatus(StrEnum):
    UPCOMING = "upcoming"
    DUE = "due"
    TAKEN = "taken"
    TAKEN_LATE = "taken_late"
    SKIPPED = "skipped"
    MISSED = "missed"


class DoseNotFoundError(Exception):
    """Not one of today's doses for this patient."""


class TooEarlyError(Exception):
    def __init__(self, opens_at: datetime) -> None:
        super().__init__("Too early to record this dose")
        self.opens_at = opens_at


class AnswerTooOldError(Exception):
    """The patient answered too long ago for it to be recorded now."""


class AlreadyAnsweredError(Exception):
    """The dose already has a different answer. Undo it first."""


class UndoNotAllowedError(Exception):
    """Nothing to undo, or the time to undo has passed."""


@dataclass(frozen=True)
class DoseView:
    dose_id: str
    medicine_id: str
    name: str
    dose: str | None
    at: datetime
    status: DoseStatus
    answered_at: datetime | None
    skip_reason: SkipReason | None
    can_answer: bool
    can_undo: bool


@dataclass(frozen=True)
class TodayView:
    day: date
    doses: list[DoseView]


def _answered_at(record: dict[str, Any]) -> datetime | None:
    value = record.get("effectiveDateTime")
    return parse_datetime(value, UTC) if isinstance(value, str) and "T" in value else None


def _skip_reason(record: dict[str, Any]) -> SkipReason | None:
    for concept in record.get("statusReason") or []:
        for coding in concept.get("coding") or []:
            if coding.get("system") == SKIP_REASON_SYSTEM:
                try:
                    return SkipReason(coding.get("code"))
                except ValueError:
                    return None
    return None


def _dose_key(record: dict[str, Any]) -> str | None:
    for identifier in record.get("identifier") or []:
        if identifier.get("system") == DOSE_SYSTEM and identifier.get("value"):
            return str(identifier["value"])
    return None


class MedicineService:
    def __init__(
        self,
        settings: Settings,
        medplum: MedplumClient,
        auth: AuthService,
        now: Callable[[], datetime] = lambda: datetime.now(UTC),
    ) -> None:
        self._medplum = medplum
        self._auth = auth
        self._now = now
        self._tz = settings.timezone
        self._missed_after = timedelta(minutes=settings.dose_missed_after_minutes)
        self._early = timedelta(minutes=settings.dose_early_minutes)
        self._undo = timedelta(minutes=settings.dose_undo_minutes)
        self._answer_max_age = timedelta(days=settings.dose_answer_max_age_days)

    # ------------------------------------------------------------ public

    async def medicines(self, access_token: str) -> list[Medicine]:
        patient_id = await self._patient_id(access_token)
        return await self._medicines(access_token, patient_id)

    async def today(self, access_token: str) -> TodayView:
        patient_id = await self._patient_id(access_token)
        now = self._now()
        day = now.astimezone(self._tz).date()
        doses = doses_on(await self._medicines(access_token, patient_id), day, self._tz)
        answers = await self._answers(access_token, patient_id, day)
        return TodayView(day, [self._view(d, answers.get(d.dose_id), now) for d in doses])

    async def answer(
        self,
        access_token: str,
        dose_id: str,
        answer: Answer,
        skip_reason: SkipReason | None = None,
        answered_at: datetime | None = None,
    ) -> DoseView:
        """Record an answer. `answered_at` is when the patient gave it, if the app says so."""
        patient_id = await self._patient_id(access_token)
        now = self._now()
        at = self._answer_time(answered_at, now)
        dose, existing = await self._find_dose(access_token, patient_id, dose_id, at)
        if existing is not None:
            if self._same_answer(existing, answer):
                return self._view(dose, existing, now)  # sent twice: nothing more to do
            raise AlreadyAnsweredError
        if at < dose.at - self._early:
            raise TooEarlyError(dose.at - self._early)

        record = self._record(patient_id, dose, answer, skip_reason, at)
        saved, _ = await self._medplum.create(
            access_token, record, if_none_exist=f"identifier={DOSE_SYSTEM}|{dose.dose_id}"
        )
        if not self._same_answer(saved, answer):
            # Another device answered differently at the same moment.
            raise AlreadyAnsweredError
        logger.info("Dose answer recorded")
        return self._view(dose, saved, now)

    async def undo(self, access_token: str, dose_id: str) -> DoseView:
        patient_id = await self._patient_id(access_token)
        now = self._now()
        dose, existing = await self._find_dose(access_token, patient_id, dose_id, now)
        if existing is None or not self._can_undo(existing, now):
            raise UndoNotAllowedError
        existing["status"] = "entered-in-error"
        for identifier in existing.get("identifier") or []:
            if identifier.get("system") == DOSE_SYSTEM:
                identifier["system"] = UNDONE_DOSE_SYSTEM
        await self._medplum.update(access_token, existing)  # VersionConflictError if changed
        logger.info("Dose answer undone")
        return self._view(dose, None, now)

    # ------------------------------------------------------------ reading

    async def _patient_id(self, access_token: str) -> str:
        return (await self._auth.me(access_token)).patient_id

    async def _medicines(self, access_token: str, patient_id: str) -> list[Medicine]:
        result = await self._medplum.search(
            access_token,
            "MedicationRequest",
            [
                ("subject", f"Patient/{patient_id}"),
                ("status", "active"),
                ("_include", "MedicationRequest:medication"),
                ("_count", "100"),
            ],
        )
        included = {
            f"{r.get('resourceType')}/{r.get('id')}": r
            for r in result.included
            if r.get("resourceType") == "Medication"
        }
        medicines = [
            medicine
            for request in result.matches
            if (request.get("subject") or {}).get("reference") == f"Patient/{patient_id}"
            and (medicine := medicine_from(request, included, self._tz)) is not None
        ]
        return sorted(medicines, key=lambda m: (m.name.lower(), m.id))

    async def _answers(
        self, access_token: str, patient_id: str, day: date
    ) -> dict[str, dict[str, Any]]:
        """Today's answers, by dose ID. Answers are only allowed on the dose's own day, so
        searching by the day's answer time finds them all."""
        start = datetime.combine(day, datetime.min.time(), tzinfo=self._tz)
        result = await self._medplum.search(
            access_token,
            "MedicationAdministration",
            [
                ("subject", f"Patient/{patient_id}"),
                ("status", "completed,not-done"),
                ("effective-time", f"ge{start.astimezone(UTC).isoformat()}"),
                ("effective-time", f"lt{(start + timedelta(days=1)).astimezone(UTC).isoformat()}"),
                ("_count", "500"),
            ],
        )
        answers: dict[str, dict[str, Any]] = {}
        for record in result.matches:
            key = _dose_key(record)
            if key and record.get("status") in ("completed", "not-done"):
                answers.setdefault(key, record)
        return answers

    async def _find_dose(
        self, access_token: str, patient_id: str, dose_id: str, at: datetime
    ) -> tuple[ScheduledDose, dict[str, Any] | None]:
        """The dose on the day of `at`, and its answer. A dose is only answered on its own day."""
        day = at.astimezone(self._tz).date()
        doses = doses_on(await self._medicines(access_token, patient_id), day, self._tz)
        dose = next((d for d in doses if d.dose_id == dose_id), None)
        if dose is None:
            raise DoseNotFoundError
        answers = await self._answers(access_token, patient_id, day)
        return dose, answers.get(dose_id)

    # ------------------------------------------------------------ rules

    def _answer_time(self, answered_at: datetime | None, now: datetime) -> datetime:
        # A time in the future means the phone's clock is wrong. The answer still counts, with
        # the time it arrived.
        if answered_at is None or answered_at > now:
            return now
        if now - answered_at > self._answer_max_age:
            raise AnswerTooOldError
        return answered_at

    @staticmethod
    def _same_answer(record: dict[str, Any], answer: Answer) -> bool:
        expected = "completed" if answer is Answer.TAKEN else "not-done"
        return record.get("status") == expected

    def _can_undo(self, record: dict[str, Any], now: datetime) -> bool:
        answered = _answered_at(record)
        return answered is not None and now - answered <= self._undo

    def _view(self, dose: ScheduledDose, record: dict[str, Any] | None, now: datetime) -> DoseView:
        answered = _answered_at(record) if record else None
        if record is not None and record.get("status") == "completed":
            late = answered is not None and answered > dose.at + self._missed_after
            status = DoseStatus.TAKEN_LATE if late else DoseStatus.TAKEN
        elif record is not None:
            status = DoseStatus.SKIPPED
        elif now < dose.at:
            status = DoseStatus.UPCOMING
        elif now < dose.at + self._missed_after:
            status = DoseStatus.DUE
        else:
            status = DoseStatus.MISSED
        return DoseView(
            dose_id=dose.dose_id,
            medicine_id=dose.medicine.id,
            name=dose.medicine.name,
            dose=dose.medicine.dose,
            at=dose.at,
            status=status,
            answered_at=answered,
            skip_reason=_skip_reason(record) if record else None,
            can_answer=record is None and now >= dose.at - self._early,
            can_undo=record is not None and self._can_undo(record, now),
        )

    def _record(
        self,
        patient_id: str,
        dose: ScheduledDose,
        answer: Answer,
        skip_reason: SkipReason | None,
        at: datetime,
    ) -> dict[str, Any]:
        patient = {"reference": f"Patient/{patient_id}"}
        record: dict[str, Any] = {
            "resourceType": "MedicationAdministration",
            "identifier": [{"system": DOSE_SYSTEM, "value": dose.dose_id}],
            "status": "completed" if answer is Answer.TAKEN else "not-done",
            **dose.medicine.medication,
            "subject": patient,
            "effectiveDateTime": at.astimezone(UTC).isoformat(timespec="seconds"),
            "performer": [{"actor": patient}],
            "request": {"reference": f"MedicationRequest/{dose.medicine.id}"},
            "extension": [
                {
                    "url": SCHEDULED_TIME_URL,
                    "valueDateTime": dose.at.isoformat(timespec="seconds"),
                }
            ],
        }
        if "medicationCodeableConcept" not in record and "medicationReference" not in record:
            record["medicationCodeableConcept"] = {"text": dose.medicine.name}
        if answer is Answer.SKIPPED and skip_reason is not None:
            text = SKIP_REASON_TEXT[skip_reason]
            record["statusReason"] = [
                {
                    "coding": [
                        {"system": SKIP_REASON_SYSTEM, "code": skip_reason.value, "display": text}
                    ],
                    "text": text,
                }
            ]
        return record
