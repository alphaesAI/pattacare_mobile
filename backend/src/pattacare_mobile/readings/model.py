"""Readings from home devices, as FHIR vital-sign Observations, and back.

Codes are LOINC, as in the FHIR vital-signs profile and in the main PattaCare test data. Units
are UCUM. Blood pressure is one Observation with systolic and diastolic components. A pulse
measured with blood pressure or oxygen is saved as its own heart-rate Observation.

The high/low ranges and the out-of-range message below are a **draft**. The ranges are common
adult reference ranges. A doctor must confirm both before real use (approval A10 in
docs/approvals.md).
"""

import re
from dataclasses import dataclass, replace
from datetime import UTC, datetime
from enum import StrEnum
from typing import Any

LOINC = "http://loinc.org"
UCUM = "http://unitsofmeasure.org"
CATEGORY_SYSTEM = "http://terminology.hl7.org/CodeSystem/observation-category"
INTERPRETATION_SYSTEM = "http://terminology.hl7.org/CodeSystem/v3-ObservationInterpretation"
READING_ID_SYSTEM = "https://pattacare.com/fhir/patient-reading"
DELETED_READING_ID_SYSTEM = "https://pattacare.com/fhir/patient-reading-deleted"
SOURCE_SYSTEM = "https://pattacare.com/fhir/CodeSystem/reading-source"

VITAL_SIGNS = {
    "coding": [{"system": CATEGORY_SYSTEM, "code": "vital-signs", "display": "Vital Signs"}]
}
PULSE_PART = "#pulse"  # never part of a client ID, which cannot contain "#"
CLIENT_ID = re.compile(r"^[A-Za-z0-9\-._:]{8,100}$")
# It must not say that the care team will see the reading: nobody is alerted yet (approval A11).
OUT_OF_RANGE_MESSAGE = "This is outside the usual range. If you feel unwell, call the hospital."


class ReadingType(StrEnum):
    BLOOD_PRESSURE = "blood_pressure"
    OXYGEN = "oxygen"
    PULSE = "pulse"
    WEIGHT = "weight"


class Source(StrEnum):
    MANUAL = "manual"
    HEALTH_CONNECT = "health_connect"
    CLINIC = "clinic"  # entered by the hospital, not by the patient


@dataclass(frozen=True)
class Measure:
    code: str
    display: str
    unit: str  # UCUM code
    unit_text: str
    lowest: float  # impossible below this
    highest: float  # impossible above this
    normal_low: float | None  # draft, to be confirmed by a doctor
    normal_high: float | None
    decimals: int = 0


SYSTOLIC = Measure("8480-6", "Systolic blood pressure", "mm[Hg]", "mmHg", 50, 260, 90, 139)
DIASTOLIC = Measure("8462-4", "Diastolic blood pressure", "mm[Hg]", "mmHg", 30, 160, 60, 89)
OXYGEN = Measure("59408-5", "Oxygen saturation by pulse oximetry", "%", "%", 50, 100, 95, None)
PULSE = Measure("8867-4", "Heart rate", "/min", "beats/min", 30, 220, 60, 100)
WEIGHT = Measure("29463-7", "Body weight", "kg", "kg", 2, 300, None, None, decimals=1)

BP_PANEL = ("85354-9", "Blood pressure panel with all children optional")
OXYGEN_EXTRA_CODING = {"system": LOINC, "code": "2708-6", "display": "Oxygen saturation"}

SINGLE: dict[ReadingType, Measure] = {
    ReadingType.OXYGEN: OXYGEN,
    ReadingType.PULSE: PULSE,
    ReadingType.WEIGHT: WEIGHT,
}
TYPE_BY_CODE = {
    BP_PANEL[0]: ReadingType.BLOOD_PRESSURE,
    OXYGEN.code: ReadingType.OXYGEN,
    OXYGEN_EXTRA_CODING["code"]: ReadingType.OXYGEN,
    PULSE.code: ReadingType.PULSE,
    WEIGHT.code: ReadingType.WEIGHT,
}
# Every value a reading can hold, by the name used in the API. `bpm` also covers the optional pulse.
MEASURES: dict[str, Measure] = {
    "systolic": SYSTOLIC,
    "diastolic": DIASTOLIC,
    "spo2": OXYGEN,
    "bpm": PULSE,
    "kg": WEIGHT,
}
ALL_CODES = ",".join(f"{LOINC}|{code}" for code in TYPE_BY_CODE)


@dataclass(frozen=True)
class NewReading:
    """One reading as the app sends it."""

    client_id: str  # Health Connect record ID, or a one-time ID the phone makes for typed entries
    type: ReadingType
    values: dict[str, float]  # systolic+diastolic, spo2, bpm or kg; plus optional pulse
    measured_at: datetime
    source: Source
    device: str | None = None


@dataclass(frozen=True)
class Reading:
    """One saved reading, as the app shows it."""

    id: str
    type: ReadingType
    values: dict[str, float]
    measured_at: datetime
    source: Source
    device: str | None
    out_of_range: bool
    recorded_at: datetime | None
    key: str | None = None  # our identifier; a pulse taken with another reading ends in #pulse
    measured_with: str | None = None  # for such a pulse: the ID of that other reading


# ------------------------------------------------------------------ checks


def _rounded(measure: Measure, value: float) -> float:
    return round(value, measure.decimals)


def problem(reading: NewReading) -> str | None:
    """Why a reading cannot be real, or None. The message is safe to show the patient."""
    for name, measure in _measures(reading.type):
        value = reading.values.get(name)
        if value is None:
            return f"{measure.display} is missing."
        if not measure.lowest <= value <= measure.highest:
            return (
                f"{measure.display} must be between {measure.lowest:g} and "
                f"{measure.highest:g} {measure.unit_text}."
            )
    pulse = reading.values.get("pulse")
    if pulse is not None and not PULSE.lowest <= pulse <= PULSE.highest:
        return f"Pulse must be between {PULSE.lowest:g} and {PULSE.highest:g} beats/min."
    if reading.type is ReadingType.BLOOD_PRESSURE and (
        reading.values["systolic"] <= reading.values["diastolic"]
    ):
        return "The top number (systolic) must be higher than the bottom number (diastolic)."
    return None


def _measures(kind: ReadingType) -> list[tuple[str, Measure]]:
    if kind is ReadingType.BLOOD_PRESSURE:
        return [("systolic", SYSTOLIC), ("diastolic", DIASTOLIC)]
    return [({"oxygen": "spo2", "pulse": "bpm", "weight": "kg"}[kind.value], SINGLE[kind])]


def _flag(measure: Measure, value: float) -> str | None:
    if measure.normal_low is not None and value < measure.normal_low:
        return "L"
    if measure.normal_high is not None and value > measure.normal_high:
        return "H"
    return None


# ------------------------------------------------------------------ to FHIR


def _quantity(measure: Measure, value: float) -> dict[str, Any]:
    return {
        "value": _rounded(measure, value),
        "unit": measure.unit_text,
        "system": UCUM,
        "code": measure.unit,
    }


def _interpretation(flag: str | None) -> list[dict[str, Any]]:
    if flag is None:
        return []
    display = {"H": "High", "L": "Low"}[flag]
    return [{"coding": [{"system": INTERPRETATION_SYSTEM, "code": flag, "display": display}]}]


def _concept(code: str, display: str) -> dict[str, Any]:
    return {"coding": [{"system": LOINC, "code": code, "display": display}], "text": display}


def reading_key(reading: NewReading, part: str = "") -> str:
    """The identifier that stops the same reading being saved twice."""
    return f"{reading.source.value}:{reading.client_id}{part}"


def observations(reading: NewReading, patient_id: str, now: datetime) -> list[dict[str, Any]]:
    """The Observations for one reading: the reading itself, then its pulse if one was sent."""
    patient = {"reference": f"Patient/{patient_id}"}

    def base(key: str) -> dict[str, Any]:
        resource: dict[str, Any] = {
            "resourceType": "Observation",
            "meta": {"tag": [{"system": SOURCE_SYSTEM, "code": reading.source.value}]},
            "identifier": [{"system": READING_ID_SYSTEM, "value": key}],
            "status": "final",
            "category": [VITAL_SIGNS],
            "subject": patient,
            "performer": [patient],
            "effectiveDateTime": reading.measured_at.astimezone(UTC).isoformat(timespec="seconds"),
            "issued": now.astimezone(UTC).isoformat(timespec="seconds"),
        }
        if reading.device:
            resource["device"] = {"display": reading.device}
        return resource

    main = base(reading_key(reading))
    if reading.type is ReadingType.BLOOD_PRESSURE:
        flags = []
        components = []
        for name, measure in _measures(reading.type):
            value = reading.values[name]
            flag = _flag(measure, value)
            flags.append(flag)
            component: dict[str, Any] = {
                "code": _concept(measure.code, measure.display),
                "valueQuantity": _quantity(measure, value),
            }
            if flag:
                component["interpretation"] = _interpretation(flag)
            components.append(component)
        main["code"] = _concept(*BP_PANEL)
        main["component"] = components
        overall = "H" if "H" in flags else "L" if "L" in flags else None
    else:
        ((name, measure),) = _measures(reading.type)
        value = reading.values[name]
        main["code"] = _concept(measure.code, measure.display)
        if reading.type is ReadingType.OXYGEN:
            main["code"]["coding"].append(OXYGEN_EXTRA_CODING)
        main["valueQuantity"] = _quantity(measure, value)
        overall = _flag(measure, value)
    if overall:
        main["interpretation"] = _interpretation(overall)
    found = [main]

    pulse = reading.values.get("pulse")
    if pulse is not None and reading.type is not ReadingType.PULSE:
        extra = base(reading_key(reading, PULSE_PART))
        extra["code"] = _concept(PULSE.code, PULSE.display)
        extra["valueQuantity"] = _quantity(PULSE, pulse)
        flag = _flag(PULSE, pulse)
        if flag:
            extra["interpretation"] = _interpretation(flag)
        found.append(extra)
    return found


# ------------------------------------------------------------------ from FHIR


def _value(quantity: Any) -> float | None:
    value = quantity.get("value") if isinstance(quantity, dict) else None
    return float(value) if isinstance(value, int | float) else None


def _parse_instant(value: Any) -> datetime | None:
    if not isinstance(value, str) or "T" not in value:
        return None
    try:
        parsed = datetime.fromisoformat(value)
    except ValueError:
        return None
    return parsed if parsed.tzinfo else parsed.replace(tzinfo=UTC)


def source_of(observation: dict[str, Any]) -> Source:
    for tag in (observation.get("meta") or {}).get("tag") or []:
        if tag.get("system") == SOURCE_SYSTEM:
            try:
                return Source(tag.get("code"))
            except ValueError:
                break
    return Source.CLINIC


def reading_from(observation: dict[str, Any]) -> Reading | None:
    """A saved Observation as a reading, or None if it is not one of ours to show."""
    if observation.get("status") not in ("final", "amended", "corrected"):
        return None
    codes = [c.get("code") for c in (observation.get("code") or {}).get("coding") or []]
    kind = next((TYPE_BY_CODE[c] for c in codes if c in TYPE_BY_CODE), None)
    measured = _parse_instant(observation.get("effectiveDateTime"))
    if kind is None or measured is None or not observation.get("id"):
        return None
    values: dict[str, float] = {}
    if kind is ReadingType.BLOOD_PRESSURE:
        for component in observation.get("component") or []:
            code = {c.get("code") for c in (component.get("code") or {}).get("coding") or []}
            value = _value(component.get("valueQuantity"))
            if value is not None and SYSTOLIC.code in code:
                values["systolic"] = value
            elif value is not None and DIASTOLIC.code in code:
                values["diastolic"] = value
        if set(values) != {"systolic", "diastolic"}:
            return None
    else:
        value = _value(observation.get("valueQuantity"))
        if value is None:
            return None
        values[_measures(kind)[0][0]] = value
    flags = [
        coding.get("code")
        for concept in observation.get("interpretation") or []
        for coding in concept.get("coding") or []
    ]
    return Reading(
        id=str(observation["id"]),
        type=kind,
        values=values,
        measured_at=measured,
        source=source_of(observation),
        device=(observation.get("device") or {}).get("display"),
        out_of_range=any(f in ("H", "L", "HH", "LL", "A", "AA") for f in flags),
        recorded_at=_parse_instant(observation.get("issued")),
        key=next(
            (
                i.get("value")
                for i in observation.get("identifier") or []
                if i.get("system") == READING_ID_SYSTEM
            ),
            None,
        ),
    )


def link_pulses(readings: list[Reading]) -> list[Reading]:
    """Tell each pulse taken with a blood pressure or oxygen reading which one it belongs to."""
    by_key = {r.key: r.id for r in readings if r.key}
    return [
        replace(r, measured_with=by_key.get(r.key.removesuffix(PULSE_PART)))
        if r.key and r.key.endswith(PULSE_PART)
        else r
        for r in readings
    ]
