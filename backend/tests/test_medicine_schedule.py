"""How a prescription becomes dose times. Pure rules, no Medplum."""

from datetime import date, datetime, time
from typing import Any
from zoneinfo import ZoneInfo

import pytest

from pattacare_mobile.medicines.schedule import (
    Medicine,
    dose_id,
    doses_on,
    medicine_from,
    parse_datetime,
)

IST = ZoneInfo("Asia/Kolkata")
DAY = date(2026, 12, 13)


def request(dosage: dict[str, Any] | list[dict[str, Any]], **extra: Any) -> dict[str, Any]:
    return {
        "resourceType": "MedicationRequest",
        "id": "mr-1",
        "status": "active",
        "intent": "order",
        "subject": {"reference": "Patient/pat-1"},
        "medicationCodeableConcept": {"text": "Metformin 500 mg"},
        "dosageInstruction": dosage if isinstance(dosage, list) else [dosage],
        **extra,
    }


def medicine(dosage: dict[str, Any] | list[dict[str, Any]], **extra: Any) -> Medicine:
    found = medicine_from(request(dosage, **extra), {}, IST)
    assert found is not None
    return found


def times(dosage: dict[str, Any] | list[dict[str, Any]]) -> list[str]:
    return [t.strftime("%H:%M") for t in medicine(dosage).times]


def repeat(**fields: Any) -> dict[str, Any]:
    return {"timing": {"repeat": fields}}


# ------------------------------------------------------------------ dose times


def test_exact_times_are_kept_as_they_are() -> None:
    assert times(repeat(timeOfDay=["21:30:00", "09:00"])) == ["09:00", "21:30"]


@pytest.mark.parametrize(
    ("when", "expected"),
    [
        (["MORN"], ["08:00"]),
        (["ACD"], ["13:00"]),
        (["HS"], ["20:00"]),
        (["MORN", "EVE"], ["08:00", "20:00"]),
        (["PC"], ["08:00", "13:00", "20:00"]),
    ],
)
def test_times_of_day_use_the_same_slots_as_whatsapp(when: list[str], expected: list[str]) -> None:
    assert times(repeat(when=when)) == expected


@pytest.mark.parametrize(
    ("frequency", "period", "unit", "expected"),
    [
        (1, 1, "d", ["08:00"]),
        (2, 1, "d", ["08:00", "20:00"]),
        (3, 1, "d", ["08:00", "13:00", "20:00"]),
        (4, 1, "d", ["08:00", "13:00", "20:00"]),
        (1, 8, "h", ["08:00", "13:00", "20:00"]),
        (1, 12, "h", ["08:00", "20:00"]),
    ],
)
def test_times_from_how_often(frequency: int, period: int, unit: str, expected: list[str]) -> None:
    assert times(repeat(frequency=frequency, period=period, periodUnit=unit)) == expected


@pytest.mark.parametrize(("code", "expected"), [("BID", ["08:00", "20:00"]), ("QD", ["08:00"])])
def test_times_from_a_timing_code(code: str, expected: list[str]) -> None:
    assert times({"timing": {"code": {"coding": [{"code": code}]}}}) == expected


@pytest.mark.parametrize(
    "dosage",
    [
        repeat(frequency=1, period=1, periodUnit="wk"),
        repeat(frequency=1, period=2, periodUnit="d"),
        {"text": "Take as advised"},
        {"timing": {"code": {"coding": [{"code": "UNKNOWN"}]}}},
    ],
)
def test_no_scheduled_doses_when_the_day_or_time_is_not_known(dosage: dict[str, Any]) -> None:
    found = medicine(dosage)

    assert found.times == ()
    assert not found.as_needed


def test_when_needed_medicines_are_listed_without_doses() -> None:
    found = medicine({"asNeededBoolean": True, **repeat(frequency=3, period=1, periodUnit="d")})

    assert found.as_needed
    assert found.times == ()


def test_several_dosage_lines_are_combined() -> None:
    assert times([repeat(timeOfDay=["07:30"]), repeat(when=["HS"])]) == ["07:30", "20:00"]


def test_bad_times_are_ignored() -> None:
    assert times(repeat(timeOfDay=["25:00", "9am", "18:15"])) == ["18:15"]


# ------------------------------------------------------------------ what is shown


def test_name_dose_and_instructions() -> None:
    found = medicine(
        {
            "text": "After food",
            "patientInstruction": "Drink a full glass of water",
            "doseAndRate": [{"doseQuantity": {"value": 2.5, "unit": "ml"}}],
            **repeat(when=["MORN"]),
        }
    )

    assert found.name == "Metformin 500 mg"
    assert found.dose == "2.5 ml"
    assert found.instructions == "After food Drink a full glass of water"


def test_name_from_a_linked_medication_record() -> None:
    source = request(repeat(when=["MORN"]))
    del source["medicationCodeableConcept"]
    source["medicationReference"] = {"reference": "Medication/med-1"}
    included = {
        "Medication/med-1": {
            "resourceType": "Medication",
            "code": {"coding": [{"display": "Atorvastatin 10 mg"}]},
        }
    }

    found = medicine_from(source, included, IST)

    assert found is not None
    assert found.name == "Atorvastatin 10 mg"
    assert found.medication == {"medicationReference": {"reference": "Medication/med-1"}}


@pytest.mark.parametrize(
    "extra",
    [{"status": "on-hold"}, {"status": "completed"}, {"doNotPerform": True}, {"id": "bad id!"}],
)
def test_stopped_or_odd_prescriptions_are_not_shown(extra: dict[str, Any]) -> None:
    assert medicine_from(request(repeat(when=["MORN"]), **extra), {}, IST) is None


# ------------------------------------------------------------------ start and end


def test_doses_only_between_start_and_end() -> None:
    found = medicine(
        {
            "timing": {
                "repeat": {
                    "when": ["MORN", "NOON", "EVE"],
                    "boundsPeriod": {"start": "2026-12-13T12:00:00+05:30", "end": "2026-12-15"},
                }
            }
        }
    )

    assert [d.at.strftime("%H:%M") for d in doses_on([found], DAY, IST)] == ["13:00", "20:00"]
    assert len(doses_on([found], date(2026, 12, 15), IST)) == 3  # the end day is included
    assert doses_on([found], date(2026, 12, 16), IST) == []
    assert doses_on([found], date(2026, 12, 12), IST) == []


def test_a_course_of_some_days_counts_from_the_prescription_date() -> None:
    found = medicine(
        {"timing": {"repeat": {"when": ["MORN"], "boundsDuration": {"value": 5, "code": "d"}}}},
        authoredOn="2026-12-10",
    )

    assert len(doses_on([found], date(2026, 12, 14), IST)) == 1
    assert doses_on([found], date(2026, 12, 15), IST) == []


def test_validity_period_is_used_when_the_timing_has_no_bounds() -> None:
    found = medicine(
        repeat(when=["MORN"]), dispenseRequest={"validityPeriod": {"end": "2026-12-12"}}
    )

    assert doses_on([found], DAY, IST) == []


@pytest.mark.parametrize(
    ("value", "end", "expected"),
    [
        ("2026-12-13", False, datetime(2026, 12, 13, tzinfo=IST)),
        ("2026-12-13", True, datetime.combine(DAY, time.max, tzinfo=IST)),
        ("2026-12", True, datetime.combine(date(2026, 12, 31), time.max, tzinfo=IST)),
        ("2026", False, datetime(2026, 1, 1, tzinfo=IST)),
        ("2026-12-13T09:00:00", False, datetime(2026, 12, 13, 9, tzinfo=IST)),
        ("not a date", False, None),
    ],
)
def test_fhir_dates(value: str, end: bool, expected: datetime | None) -> None:
    assert parse_datetime(value, IST, end=end) == expected


# ------------------------------------------------------------------ dose IDs


def test_a_dose_id_is_fixed_and_uses_utc() -> None:
    at = datetime(2026, 12, 13, 8, 0, tzinfo=IST)

    assert dose_id("mr-1", at) == "mr-1_202612130230"
    assert dose_id("mr-1", at) == dose_id("mr-1", at)


def test_doses_are_in_time_order() -> None:
    first = medicine(repeat(when=["EVE"]))
    second = medicine_from(
        {
            **request(repeat(when=["MORN"])),
            "id": "mr-2",
            "medicationCodeableConcept": {"text": "B"},
        },
        {},
        IST,
    )
    assert second is not None

    found = doses_on([first, second], DAY, IST)

    assert [(d.medicine.id, d.at.hour) for d in found] == [("mr-2", 8), ("mr-1", 20)]
