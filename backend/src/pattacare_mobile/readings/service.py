"""Readings for the signed-in patient: save, list and delete a wrong typed entry.

Every Medplum call uses the patient's own token, so Medplum's patient access policy applies.
Each reading is saved with FHIR conditional create on its identifier (source + the phone's ID
for it), so a repeated send or a repeated Health Connect sync never makes copies.
"""

import logging
from collections.abc import Callable
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from enum import StrEnum
from typing import Any

from ..auth.service import AuthService
from ..config import Settings
from ..medplum.client import MedplumClient
from .model import (
    ALL_CODES,
    DELETED_READING_ID_SYSTEM,
    LOINC,
    OUT_OF_RANGE_MESSAGE,
    PULSE_PART,
    READING_ID_SYSTEM,
    NewReading,
    Reading,
    ReadingType,
    Source,
    link_pulses,
    observations,
    problem,
    reading_from,
)

logger = logging.getLogger("pattacare_mobile.readings")

FUTURE_ALLOWANCE = timedelta(minutes=5)  # phone clocks drift a little
BP_CODE = "85354-9"
TYPE_CODES = {
    ReadingType.BLOOD_PRESSURE: f"{LOINC}|{BP_CODE}",
    ReadingType.OXYGEN: f"{LOINC}|59408-5,{LOINC}|2708-6",
    ReadingType.PULSE: f"{LOINC}|8867-4",
    ReadingType.WEIGHT: f"{LOINC}|29463-7",
}


class SaveStatus(StrEnum):
    SAVED = "saved"
    ALREADY_SAVED = "already_saved"
    REFUSED = "refused"


@dataclass(frozen=True)
class SaveResult:
    client_id: str
    status: SaveStatus
    reading: Reading | None = None
    message: str | None = None  # why it was refused, or the out-of-range note


class ReadingNotFoundError(Exception):
    """No such reading for this patient."""


class DeleteNotAllowedError(Exception):
    """Only the patient's own typed readings, within a few minutes of saving."""


class ReadingService:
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
        self._max_age = {
            Source.MANUAL: timedelta(days=settings.reading_manual_max_age_days),
            Source.HEALTH_CONNECT: timedelta(days=settings.reading_sync_max_age_days),
        }
        self._delete_window = timedelta(minutes=settings.reading_delete_minutes)

    # ------------------------------------------------------------ save

    async def save(self, access_token: str, readings: list[NewReading]) -> list[SaveResult]:
        """Save readings one by one. A refused reading does not stop the others."""
        patient_id = (await self._auth.me(access_token)).patient_id
        now = self._now()
        results = [await self._save_one(access_token, patient_id, r, now) for r in readings]
        logger.info("Readings received")
        return results

    async def _save_one(
        self, access_token: str, patient_id: str, reading: NewReading, now: datetime
    ) -> SaveResult:
        refused = self._time_problem(reading, now) or problem(reading)
        if refused:
            return SaveResult(reading.client_id, SaveStatus.REFUSED, message=refused)
        main, created, unusual = None, False, False
        for resource in observations(reading, patient_id, now):
            key = resource["identifier"][0]["value"]
            saved, new = await self._medplum.create(
                access_token, resource, if_none_exist=f"identifier={READING_ID_SYSTEM}|{key}"
            )
            if main is None:
                main, created = saved, new
            # The pulse counts too: 120/80 with a pulse of 130 also gets the message.
            part = reading_from(saved)
            unusual = unusual or (part is not None and part.out_of_range)
        shown = reading_from(main) if main else None
        return SaveResult(
            reading.client_id,
            SaveStatus.SAVED if created else SaveStatus.ALREADY_SAVED,
            shown,
            OUT_OF_RANGE_MESSAGE if unusual else None,
        )

    def _time_problem(self, reading: NewReading, now: datetime) -> str | None:
        if reading.source is Source.CLINIC:
            return "Only readings from the app can be sent."
        if reading.measured_at > now + FUTURE_ALLOWANCE:
            return "The time of the reading is in the future."
        if reading.measured_at < now - self._max_age[reading.source]:
            days = self._max_age[reading.source].days
            return f"Readings older than {days} days cannot be added."
        return None

    # ------------------------------------------------------------ list

    async def recent(self, access_token: str, kind: ReadingType | None, days: int) -> list[Reading]:
        patient_id = (await self._auth.me(access_token)).patient_id
        since = self._now() - timedelta(days=days)
        result = await self._medplum.search(
            access_token,
            "Observation",
            [
                ("subject", f"Patient/{patient_id}"),
                ("category", "vital-signs"),
                ("code", TYPE_CODES[kind] if kind else ALL_CODES),
                ("date", f"ge{since.astimezone(UTC).isoformat(timespec='seconds')}"),
                ("_sort", "-date"),
                ("_count", "500"),
            ],
        )
        readings = [
            reading
            for observation in result.matches
            if (observation.get("subject") or {}).get("reference") == f"Patient/{patient_id}"
            and (reading := reading_from(observation)) is not None
            and (kind is None or reading.type is kind)
        ]
        return sorted(link_pulses(readings), key=lambda r: r.measured_at, reverse=True)

    def delete_until(self, reading: Reading) -> datetime | None:
        """The last moment the patient may delete this reading, or None if they never may."""
        if reading.source is not Source.MANUAL or reading.recorded_at is None:
            return None
        return reading.recorded_at + self._delete_window

    def can_delete(self, reading: Reading) -> bool:
        until = self.delete_until(reading)
        return until is not None and self._now() <= until

    @property
    def manual_max_age_days(self) -> int:
        return self._max_age[Source.MANUAL].days

    # ------------------------------------------------------------ delete

    async def delete(self, access_token: str, reading_id: str) -> None:
        """Mark a wrong typed reading as entered in error, with its pulse if it had one."""
        patient_id = (await self._auth.me(access_token)).patient_id
        observation = await self._medplum.read(access_token, "Observation", reading_id)
        if (
            observation is None
            or (observation.get("subject") or {}).get("reference") != f"Patient/{patient_id}"
            or observation.get("status") == "entered-in-error"
        ):
            raise ReadingNotFoundError
        reading = reading_from(observation)
        if reading is None or not self.can_delete(reading):
            raise DeleteNotAllowedError
        key = next(
            (
                i.get("value")
                for i in observation.get("identifier") or []
                if i.get("system") == READING_ID_SYSTEM
            ),
            None,
        )
        await self._mark_deleted(access_token, observation)
        if key:
            pulse = await self._medplum.search(
                access_token,
                "Observation",
                [
                    ("subject", f"Patient/{patient_id}"),
                    ("identifier", f"{READING_ID_SYSTEM}|{key}{PULSE_PART}"),
                ],
            )
            for extra in pulse.matches:
                await self._mark_deleted(access_token, extra)
        logger.info("Reading deleted")

    async def _mark_deleted(self, access_token: str, observation: dict[str, Any]) -> None:
        observation["status"] = "entered-in-error"
        for identifier in observation.get("identifier") or []:
            if identifier.get("system") == READING_ID_SYSTEM:
                identifier["system"] = DELETED_READING_ID_SYSTEM
        await self._medplum.update(access_token, observation)
