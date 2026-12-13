"""How a reading becomes FHIR, which values are refused, and how it is read back. No Medplum."""

from datetime import UTC, datetime
from typing import Any

import pytest

from pattacare_mobile.readings.model import (
    READING_ID_SYSTEM,
    SOURCE_SYSTEM,
    NewReading,
    ReadingType,
    Source,
    observations,
    problem,
    reading_from,
)

NOW = datetime(2026, 12, 13, 10, 0, tzinfo=UTC)
MEASURED = datetime(2026, 12, 13, 9, 30, tzinfo=UTC)


def new(kind: ReadingType, source: Source = Source.MANUAL, **values: float) -> NewReading:
    return NewReading("phone-id-0001", kind, values, MEASURED, source, "Omron HEM-7120")


def codes(observation: dict[str, Any]) -> list[str]:
    return [c["code"] for c in observation["code"]["coding"]]


def flags(item: dict[str, Any]) -> list[str]:
    return [c["code"] for i in item.get("interpretation", []) for c in i["coding"]]


# ------------------------------------------------------------------ to FHIR


def test_blood_pressure_is_one_record_with_two_parts() -> None:
    (bp,) = observations(new(ReadingType.BLOOD_PRESSURE, systolic=122, diastolic=78), "pat-1", NOW)

    assert codes(bp) == ["85354-9"]
    assert [(codes(c)[0], c["valueQuantity"]["value"]) for c in bp["component"]] == [
        ("8480-6", 122),
        ("8462-4", 78),
    ]
    assert bp["component"][0]["valueQuantity"]["code"] == "mm[Hg]"
    assert bp["category"][0]["coding"][0]["code"] == "vital-signs"
    assert bp["status"] == "final"
    assert bp["subject"] == bp["performer"][0] == {"reference": "Patient/pat-1"}
    assert bp["effectiveDateTime"] == "2026-12-13T09:30:00+00:00"
    assert bp["issued"] == "2026-12-13T10:00:00+00:00"
    assert bp["device"] == {"display": "Omron HEM-7120"}
    assert bp["identifier"] == [{"system": READING_ID_SYSTEM, "value": "manual:phone-id-0001"}]
    assert bp["meta"]["tag"] == [{"system": SOURCE_SYSTEM, "code": "manual"}]
    assert "interpretation" not in bp


def test_high_blood_pressure_is_marked_high() -> None:
    (bp,) = observations(new(ReadingType.BLOOD_PRESSURE, systolic=165, diastolic=85), "pat-1", NOW)

    assert flags(bp) == ["H"]
    assert flags(bp["component"][0]) == ["H"]
    assert flags(bp["component"][1]) == []


def test_oxygen_with_pulse_gives_two_records() -> None:
    oxygen, pulse = observations(
        new(ReadingType.OXYGEN, Source.HEALTH_CONNECT, spo2=92, pulse=110), "pat-1", NOW
    )

    assert codes(oxygen) == ["59408-5", "2708-6"]
    assert oxygen["valueQuantity"]["value"] == 92
    assert flags(oxygen) == ["L"]
    assert codes(pulse) == ["8867-4"]
    assert flags(pulse) == ["H"]
    assert pulse["identifier"][0]["value"] == "health_connect:phone-id-0001#pulse"
    assert pulse["meta"]["tag"][0]["code"] == "health_connect"


def test_weight_is_kept_to_one_decimal_and_never_marked() -> None:
    (weight,) = observations(new(ReadingType.WEIGHT, kg=72.46), "pat-1", NOW)

    assert weight["valueQuantity"] == {
        "value": 72.5,
        "unit": "kg",
        "system": "http://unitsofmeasure.org",
        "code": "kg",
    }
    assert "interpretation" not in weight


# ------------------------------------------------------------------ refused values


@pytest.mark.parametrize(
    ("kind", "values", "expected"),
    [
        (ReadingType.BLOOD_PRESSURE, {"systolic": 50, "diastolic": 30}, None),
        (ReadingType.BLOOD_PRESSURE, {"systolic": 260, "diastolic": 160}, None),
        (ReadingType.BLOOD_PRESSURE, {"systolic": 49, "diastolic": 30}, "between 50 and 260"),
        (ReadingType.BLOOD_PRESSURE, {"systolic": 261, "diastolic": 90}, "between 50 and 260"),
        (ReadingType.BLOOD_PRESSURE, {"systolic": 120, "diastolic": 161}, "between 30 and 160"),
        (ReadingType.BLOOD_PRESSURE, {"systolic": 80, "diastolic": 80}, "must be higher"),
        (ReadingType.BLOOD_PRESSURE, {"systolic": 120}, "missing"),
        (ReadingType.BLOOD_PRESSURE, {"systolic": 120, "diastolic": 80, "pulse": 20}, "Pulse"),
        (ReadingType.OXYGEN, {"spo2": 100}, None),
        (ReadingType.OXYGEN, {"spo2": 101}, "between 50 and 100"),
        (ReadingType.OXYGEN, {"spo2": 49}, "between 50 and 100"),
        (ReadingType.PULSE, {"bpm": 30}, None),
        (ReadingType.PULSE, {"bpm": 221}, "between 30 and 220"),
        (ReadingType.WEIGHT, {"kg": 2}, None),
        (ReadingType.WEIGHT, {"kg": 1.9}, "between 2 and 300"),
        (ReadingType.WEIGHT, {"kg": 300.1}, "between 2 and 300"),
    ],
)
def test_impossible_values_are_refused(
    kind: ReadingType, values: dict[str, float], expected: str | None
) -> None:
    found = problem(new(kind, **values))

    if expected is None:
        assert found is None
    else:
        assert expected in (found or "")


# ------------------------------------------------------------------ from FHIR


@pytest.mark.parametrize(
    ("kind", "values"),
    [
        (ReadingType.BLOOD_PRESSURE, {"systolic": 150.0, "diastolic": 95.0}),
        (ReadingType.OXYGEN, {"spo2": 97.0}),
        (ReadingType.PULSE, {"bpm": 64.0}),
        (ReadingType.WEIGHT, {"kg": 70.2}),
    ],
)
def test_a_saved_reading_reads_back_the_same(kind: ReadingType, values: dict[str, float]) -> None:
    (resource,) = observations(new(kind, Source.HEALTH_CONNECT, **values), "pat-1", NOW)
    resource["id"] = "obs-1"

    reading = reading_from(resource)

    assert reading is not None
    assert (reading.type, reading.values, reading.source) == (kind, values, Source.HEALTH_CONNECT)
    assert reading.measured_at == MEASURED
    assert reading.recorded_at == NOW
    assert reading.device == "Omron HEM-7120"
    assert reading.out_of_range is (kind is ReadingType.BLOOD_PRESSURE)


def test_a_hospital_reading_is_shown_as_clinic() -> None:
    reading = reading_from(
        {
            "resourceType": "Observation",
            "id": "obs-9",
            "status": "final",
            "code": {"coding": [{"system": "http://loinc.org", "code": "29463-7"}]},
            "effectiveDateTime": "2026-12-12T09:00:00+05:30",
            "valueQuantity": {"value": 68},
        }
    )

    assert reading is not None
    assert reading.source is Source.CLINIC
    assert reading.recorded_at is None


@pytest.mark.parametrize(
    "change",
    [
        {"status": "entered-in-error"},
        {"status": "preliminary"},
        {"code": {"coding": [{"system": "http://loinc.org", "code": "8310-5"}]}},
        {"effectiveDateTime": "2026-12-13"},
        {"component": [{"code": {"coding": [{"code": "8480-6"}]}, "valueQuantity": {"value": 1}}]},
    ],
)
def test_records_that_are_not_readings_are_not_shown(change: dict[str, Any]) -> None:
    (resource,) = observations(
        new(ReadingType.BLOOD_PRESSURE, systolic=120, diastolic=80), "pat-1", NOW
    )
    resource["id"] = "obs-1"
    resource.update(change)

    assert reading_from(resource) is None
