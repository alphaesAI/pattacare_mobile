"""Turn FHIR MedicationRequests into the medicines the app shows and the doses it reminds about.

Timing rules match the main PattaCare backend's WhatsApp reminders, so both agree on when a
dose is due. One difference: exact times (`timeOfDay`) are kept as they are instead of being
rounded to morning, afternoon or night.

| Prescription timing                               | Dose times                     |
| ------------------------------------------------- | ------------------------------ |
| `timeOfDay`, e.g. 09:00 and 21:00                 | Those exact times              |
| `when` codes (morning, after lunch, bedtime ...)  | 08:00, 13:00 or 20:00          |
| frequency per day (1, 2, 3 or more a day)         | 08:00 / 08:00 + 20:00 / all 3  |
| `code` such as BID or TID                         | As frequency                   |
| as needed, less than daily, or free text only     | Listed, but no scheduled doses |
"""

import re
from dataclasses import dataclass, field
from datetime import UTC, date, datetime, time, timedelta, tzinfo
from typing import Any
from zoneinfo import ZoneInfo

MORNING, AFTERNOON, NIGHT = time(8, 0), time(13, 0), time(20, 0)
ALL_DAY = frozenset({MORNING, AFTERNOON, NIGHT})

# HL7 v3 TimingEvent codes used in Timing.repeat.when.
_WHEN: dict[str, frozenset[time]] = {
    **{
        c: frozenset({MORNING})
        for c in ("MORN", "MORN.early", "MORN.late", "WAKE", "CM", "ACM", "PCM")
    },
    **{
        c: frozenset({AFTERNOON})
        for c in ("NOON", "AFT", "AFT.early", "AFT.late", "CD", "ACD", "PCD")
    },
    **{
        c: frozenset({NIGHT})
        for c in ("EVE", "EVE.early", "EVE.late", "NIGHT", "PHS", "HS", "CV", "ACV", "PCV")
    },
    **{c: ALL_DAY for c in ("C", "AC", "PC")},
}

# Timing.code (http://terminology.hl7.org/CodeSystem/v3-GTSAbbreviation).
_CODE: dict[str, frozenset[time]] = {
    "QD": frozenset({MORNING}),
    "AM": frozenset({MORNING}),
    "PM": frozenset({NIGHT}),
    "BID": frozenset({MORNING, NIGHT}),
    **{c: ALL_DAY for c in ("TID", "QID", "Q4H", "Q6H", "Q8H")},
}

_PER_DAY = {"h": 24.0, "d": 1.0}
_DURATION_DAYS = {"d": 1, "wk": 7}

_TIME = re.compile(r"^([01]\d|2[0-3]):([0-5]\d)(?::[0-5]\d(?:\.\d+)?)?$")
_PARTIAL = re.compile(r"^(\d{4})(?:-(\d{2}))?$")
_FHIR_ID = re.compile(r"^[A-Za-z0-9\-.]{1,64}$")
DOSE_ID = re.compile(r"^([A-Za-z0-9\-.]{1,64})_(\d{12})$")


@dataclass(frozen=True)
class Medicine:
    id: str
    name: str
    dose: str | None
    instructions: str | None
    as_needed: bool
    times: tuple[time, ...]  # empty: no scheduled doses, so no reminders
    starts: datetime | None
    ends: datetime | None  # inclusive
    # The FHIR medication element, copied into each dose record.
    medication: dict[str, Any] = field(compare=False, repr=False, default_factory=dict)

    def active_at(self, at: datetime) -> bool:
        return (self.starts is None or at >= self.starts) and (self.ends is None or at <= self.ends)


@dataclass(frozen=True)
class ScheduledDose:
    dose_id: str
    medicine: Medicine
    at: datetime


# ------------------------------------------------------------------ parsing


def parse_datetime(value: Any, tz: tzinfo, *, end: bool = False) -> datetime | None:
    """A FHIR date or dateTime. Partial dates cover the whole period: an end of `2026-12`
    means the last moment of December. Values without a zone are read in the hospital's zone."""
    if not isinstance(value, str) or not value:
        return None
    partial = _PARTIAL.match(value)
    if partial:
        year, month = int(partial[1]), int(partial[2] or 0)
        start = datetime(year, month or 1, 1, tzinfo=tz)
        if not end:
            return start
        if month and month < 12:
            following = datetime(year, month + 1, 1, tzinfo=tz)
        else:
            following = datetime(year + 1, 1, 1, tzinfo=tz)
        return following - timedelta(microseconds=1)
    try:
        if len(value) == 10:
            day = date.fromisoformat(value)
            moment = time.max if end else time.min
            return datetime.combine(day, moment, tzinfo=tz)
        parsed = datetime.fromisoformat(value)
    except ValueError:
        return None
    return parsed if parsed.tzinfo else parsed.replace(tzinfo=tz)


def _parse_time(value: Any) -> time | None:
    match = _TIME.match(value) if isinstance(value, str) else None
    return time(int(match[1]), int(match[2])) if match else None


def _dosage_times(dosage: dict[str, Any]) -> frozenset[time] | None:
    """Dose times for one dosageInstruction, or None when it has no usable daily timing."""
    if dosage.get("asNeededBoolean") or dosage.get("asNeededCodeableConcept"):
        return None
    timing = dosage.get("timing") or {}
    repeat = timing.get("repeat") or {}

    found: set[time] = set()
    for code in repeat.get("when") or []:
        found |= _WHEN.get(code, frozenset())
    for value in repeat.get("timeOfDay") or []:
        parsed = _parse_time(value)
        if parsed:
            found.add(parsed)
    if found:
        return frozenset(found)

    unit, frequency, period = (
        repeat.get("periodUnit"),
        repeat.get("frequency"),
        repeat.get("period"),
    )
    if unit in _PER_DAY and frequency and period:
        try:
            per_day = float(frequency) * _PER_DAY[unit] / float(period)
        except (TypeError, ValueError, ZeroDivisionError):
            per_day = 0
        if per_day >= 3:
            return ALL_DAY
        if per_day >= 2:
            return frozenset({MORNING, NIGHT})
        if per_day >= 1:
            return frozenset({MORNING})
        return None  # less than daily: the day is not known

    for coding in (timing.get("code") or {}).get("coding") or []:
        if coding.get("code") in _CODE:
            return _CODE[coding["code"]]
    return None


def _concept_text(concept: Any) -> str | None:
    if not isinstance(concept, dict):
        return None
    if concept.get("text"):
        return str(concept["text"])
    for coding in concept.get("coding") or []:
        if coding.get("display"):
            return str(coding["display"])
    return None


def _name(request: dict[str, Any], included: dict[str, dict[str, Any]]) -> str:
    name = _concept_text(request.get("medicationCodeableConcept"))
    reference = request.get("medicationReference") or {}
    if not name and reference.get("reference") in included:
        name = _concept_text(included[reference["reference"]].get("code"))
    return name or str(reference.get("display") or "") or "Medicine"


def _dose(dosage: dict[str, Any]) -> str | None:
    for dose_and_rate in dosage.get("doseAndRate") or []:
        quantity = dose_and_rate.get("doseQuantity") or {}
        value = quantity.get("value")
        if isinstance(value, int | float):
            unit = str(quantity.get("unit") or quantity.get("code") or "").strip()
            return f"{value:g} {unit}".strip()
    return None


def _bounds(request: dict[str, Any], tz: ZoneInfo) -> tuple[datetime | None, datetime | None]:
    for dosage in request.get("dosageInstruction") or []:
        repeat = (dosage.get("timing") or {}).get("repeat") or {}
        period = repeat.get("boundsPeriod")
        if period:
            return (
                parse_datetime(period.get("start"), tz),
                parse_datetime(period.get("end"), tz, end=True),
            )
        duration = repeat.get("boundsDuration") or {}
        days = _DURATION_DAYS.get(str(duration.get("code") or duration.get("unit") or ""))
        starts = parse_datetime(request.get("authoredOn"), tz)
        if days and isinstance(duration.get("value"), int | float) and starts:
            first_day = starts.astimezone(tz).date()
            last_day = first_day + timedelta(days=days * float(duration["value"]) - 1)
            return starts, datetime.combine(last_day, time.max, tzinfo=tz)
    validity = (request.get("dispenseRequest") or {}).get("validityPeriod") or {}
    return (
        parse_datetime(validity.get("start"), tz),
        parse_datetime(validity.get("end"), tz, end=True),
    )


def medicine_from(
    request: dict[str, Any], included: dict[str, dict[str, Any]], tz: ZoneInfo
) -> Medicine | None:
    """The medicine one active MedicationRequest describes, or None if it should not be shown."""
    request_id = str(request.get("id") or "")
    if (
        request.get("resourceType") != "MedicationRequest"
        or request.get("status") != "active"
        or request.get("doNotPerform") is True
        or not _FHIR_ID.match(request_id)
    ):
        return None
    dosages = request.get("dosageInstruction") or []
    times: set[time] = set()
    as_needed = False
    for dosage in dosages:
        as_needed = as_needed or bool(
            dosage.get("asNeededBoolean") or dosage.get("asNeededCodeableConcept")
        )
        found = _dosage_times(dosage)
        if found:
            times |= found
    texts: list[str] = []
    for dosage in dosages:
        for text in (dosage.get("text"), dosage.get("patientInstruction")):
            if text and str(text).strip() and str(text).strip() not in texts:
                texts.append(str(text).strip())
    starts, ends = _bounds(request, tz)
    medication: dict[str, Any] = {
        key: request[key]
        for key in ("medicationCodeableConcept", "medicationReference")
        if key in request
    }
    return Medicine(
        id=request_id,
        name=_name(request, included),
        dose=next((d for d in map(_dose, dosages) if d), None),
        instructions=" ".join(texts) or None,
        as_needed=as_needed and not times,
        times=tuple(sorted(times)),
        starts=starts,
        ends=ends,
        medication=medication,
    )


# ------------------------------------------------------------------ doses


def dose_id(medicine_id: str, at: datetime) -> str:
    """A fixed ID for one dose: the prescription plus its time in UTC, e.g. `mr-1_202612130230`.
    The same dose always gets the same ID, which is what stops duplicate records."""
    return f"{medicine_id}_{at.astimezone(UTC):%Y%m%d%H%M}"


def doses_on(medicines: list[Medicine], day: date, tz: ZoneInfo) -> list[ScheduledDose]:
    """Every scheduled dose on one day, in time order."""
    doses = [
        ScheduledDose(dose_id(medicine.id, at), medicine, at)
        for medicine in medicines
        for at in (datetime.combine(day, t, tzinfo=tz) for t in medicine.times)
        if medicine.active_at(at)
    ]
    return sorted(doses, key=lambda d: (d.at, d.medicine.name.lower(), d.medicine.id))
