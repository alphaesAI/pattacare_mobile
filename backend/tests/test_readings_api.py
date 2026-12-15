"""Readings, end to end through the API, against the stand-in Medplum, with a test clock."""

import json
from collections.abc import Iterator
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from fastapi.testclient import TestClient

from pattacare_mobile.main import create_app
from tests.conftest import configured_settings
from tests.fake_medplum import FakeMedplum

NOW = datetime(2026, 12, 13, 10, 0, tzinfo=UTC)


class Clock:
    def __init__(self) -> None:
        self.now = NOW

    def __call__(self) -> datetime:
        return self.now


@pytest.fixture
def clock() -> Clock:
    return Clock()


@pytest.fixture
def patient_id(fake: FakeMedplum) -> str:
    return fake.add_patient("ARUNAI-001")


@pytest.fixture
def api(fake: FakeMedplum, clock: Clock, patient_id: str) -> Iterator[TestClient]:
    """The app, signed in as the test patient."""
    app = create_app(configured_settings(), medplum_transport=fake.transport(), now=clock)
    with TestClient(app, raise_server_exceptions=False) as client:
        client.headers["Authorization"] = f"Bearer {fake.token_for(f'Patient/{patient_id}')}"
        yield client


def bp(
    client_id: str = "typed-0001",
    systolic: float = 122,
    diastolic: float = 78,
    *,
    ago: timedelta = timedelta(minutes=5),
    source: str = "manual",
    **extra: Any,
) -> dict[str, Any]:
    return {
        "client_id": client_id,
        "type": "blood_pressure",
        "systolic": systolic,
        "diastolic": diastolic,
        "measured_at": (NOW - ago).isoformat(),
        "source": source,
        **extra,
    }


def reading(
    kind: str, client_id: str, ago: timedelta, source: str, **values: Any
) -> dict[str, Any]:
    return {
        "client_id": client_id,
        "type": kind,
        "measured_at": (NOW - ago).isoformat(),
        "source": source,
        **values,
    }


def save(api: TestClient, *readings: dict[str, Any]) -> list[dict[str, Any]]:
    response = api.post("/v1/readings", json={"readings": list(readings)})
    assert response.status_code == 200, response.text
    return list(response.json()["results"])


def listed(api: TestClient, **params: Any) -> list[dict[str, Any]]:
    response = api.get("/v1/readings", params=params)
    assert response.status_code == 200
    return list(response.json()["readings"])


# ------------------------------------------------------------------ saving


def test_a_typed_blood_pressure(api: TestClient, fake: FakeMedplum) -> None:
    (result,) = save(api, bp(device="Omron"))

    assert result["status"] == "saved"
    assert result["message"] is None
    saved = result["reading"]
    assert saved["type"] == "blood_pressure"
    assert saved["values"] == {"systolic": 122, "diastolic": 78}
    assert saved["source"] == "manual"
    assert saved["device"] == "Omron"
    assert saved["out_of_range"] is False
    assert saved["can_delete"] is True
    assert len(fake.observations) == 1


def test_a_high_reading_gets_the_calm_message(api: TestClient) -> None:
    (result,) = save(api, bp(systolic=182, diastolic=112))

    assert result["status"] == "saved"
    assert result["reading"]["out_of_range"] is True
    assert result["message"] == (
        "This is outside the usual range. If you feel unwell, call the hospital."
    )


def test_an_unusual_pulse_with_a_usual_blood_pressure_gets_the_message(api: TestClient) -> None:
    (result,) = save(api, bp(pulse=130))

    assert result["reading"]["out_of_range"] is False
    assert result["message"] is not None


def test_sending_the_same_reading_twice_saves_one_record(
    api: TestClient, fake: FakeMedplum
) -> None:
    save(api, bp(pulse=70))
    (again,) = save(api, bp(pulse=70))

    assert again["status"] == "already_saved"
    assert len(fake.observations) == 2  # blood pressure and its pulse, once each


def test_a_health_connect_batch_with_one_bad_reading(api: TestClient, fake: FakeMedplum) -> None:
    batch = [
        reading(
            "oxygen", "hc-record-0001", timedelta(hours=1), "health_connect", spo2=97, pulse=72
        ),
        reading("weight", "hc-record-0002", timedelta(days=2), "health_connect", kg=71.4),
        reading("pulse", "hc-record-0003", timedelta(hours=3), "health_connect", bpm=400),
    ]

    results = save(api, *batch)

    assert [r["status"] for r in results] == ["saved", "saved", "refused"]
    assert results[2]["message"] == "Heart rate must be between 30 and 220 beats/min."
    assert results[2]["reading"] is None
    assert len(fake.observations) == 3  # oxygen, its pulse, weight

    # The next sync sends the same records again: nothing is copied.
    assert [r["status"] for r in save(api, *batch[:2])] == ["already_saved", "already_saved"]
    assert len(fake.observations) == 3


def test_health_connect_readings_cannot_be_deleted(api: TestClient) -> None:
    (result,) = save(
        api, reading("weight", "hc-record-0002", timedelta(hours=1), "health_connect", kg=70)
    )

    assert result["reading"]["can_delete"] is False


@pytest.mark.parametrize(
    ("ago", "source", "status", "message"),
    [
        (timedelta(minutes=-4), "manual", "saved", None),
        (timedelta(minutes=-6), "manual", "refused", "The time of the reading is in the future."),
        (timedelta(days=7), "manual", "saved", None),
        (timedelta(days=7, minutes=1), "manual", "refused", "older than 7 days"),
        (timedelta(days=8), "health_connect", "saved", None),
        (timedelta(days=30, minutes=1), "health_connect", "refused", "older than 30 days"),
    ],
)
def test_reading_times(
    api: TestClient, ago: timedelta, source: str, status: str, message: str | None
) -> None:
    (result,) = save(api, bp(ago=ago, source=source))

    assert result["status"] == status
    assert message is None or message in result["message"]


@pytest.mark.parametrize(
    "body",
    [
        {"readings": []},
        {"readings": [bp()] * 101},
        {"readings": [{**bp(), "type": "temperature"}]},
        {"readings": [{**bp(), "measured_at": "2026-12-13T09:00:00"}]},
        {"readings": [{**bp(), "client_id": "short"}]},
        {"readings": [{**bp(), "client_id": "bad id with spaces"}]},
        {"readings": [{**bp(), "source": "clinic"}]},
        {"readings": [{**bp(), "device": "bad\ndevice"}]},
        {"readings": [{**bp(), "systolic": "high"}]},
        {"readings": [{k: v for k, v in bp().items() if k != "diastolic"}]},
    ],
)
def test_badly_formed_requests_are_refused(api: TestClient, body: dict[str, Any]) -> None:
    response = api.post("/v1/readings", json=body)

    assert response.status_code == 422
    assert response.json()["error"]["code"] == "invalid_request"


# ------------------------------------------------------------------ listing


def test_list_newest_first_with_hospital_readings(
    api: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    fake.add_clinic_reading(patient_id, "29463-7", 69, "kg", "2026-12-10T09:00:00+00:00")
    save(api, bp(ago=timedelta(hours=2)))
    save(api, reading("weight", "typed-0002", timedelta(hours=1), "manual", kg=70))

    found = listed(api)

    assert [(r["type"], r["source"]) for r in found] == [
        ("weight", "manual"),
        ("blood_pressure", "manual"),
        ("weight", "clinic"),
    ]
    assert found[2]["can_delete"] is False


def test_list_by_type_and_days(api: TestClient) -> None:
    save(api, bp(pulse=66))
    save(api, reading("weight", "typed-0002", timedelta(days=5), "manual", kg=70))

    assert [r["type"] for r in listed(api, type="pulse")] == ["pulse"]
    assert [r["type"] for r in listed(api, type="weight", days=3)] == []
    assert [r["type"] for r in listed(api, type="weight", days=7)] == ["weight"]
    assert api.get("/v1/readings", params={"days": 0}).status_code == 422


def test_a_pulse_says_which_reading_it_was_taken_with(api: TestClient) -> None:
    (result,) = save(api, bp(pulse=66))
    save(api, reading("pulse", "typed-0002", timedelta(hours=1), "manual", bpm=70))

    pulses = {r["values"]["bpm"]: r["measured_with"] for r in listed(api) if r["type"] == "pulse"}

    assert pulses == {66: result["reading"]["id"], 70: None}
    assert listed(api, type="pulse")[0]["measured_with"] is None


def test_delete_until_is_ten_minutes_after_saving(
    api: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    fake.add_clinic_reading(patient_id, "29463-7", 69, "kg", "2026-12-10T09:00:00+00:00")
    save(api, bp(ago=timedelta(hours=2)))

    typed, clinic = listed(api)

    assert datetime.fromisoformat(typed["delete_until"]) == NOW + timedelta(minutes=10)
    assert clinic["delete_until"] is None


def test_the_rules_for_the_phone(api: TestClient) -> None:
    rules = api.get("/v1/readings/rules").json()

    assert set(rules["measures"]) == {"systolic", "diastolic", "spo2", "bpm", "kg"}
    assert rules["measures"]["spo2"] == {
        "lowest": 50,
        "highest": 100,
        "usual_low": 95,
        "usual_high": None,
        "decimals": 0,
    }
    assert rules["measures"]["kg"]["usual_low"] is None
    assert rules["measures"]["kg"]["decimals"] == 1
    assert rules["manual_max_age_days"] == 7
    (high,) = save(api, bp(systolic=182))
    assert rules["out_of_range_message"] == high["message"]


def test_another_patients_readings_are_never_shown(api: TestClient, fake: FakeMedplum) -> None:
    other = fake.add_patient("MEENA-002", given="Meena")
    fake.add_clinic_reading(other, "29463-7", 55, "kg", "2026-12-12T09:00:00+00:00")

    assert listed(api) == []


# ------------------------------------------------------------------ deleting a wrong entry


def test_delete_a_wrong_entry_with_its_pulse(
    api: TestClient, fake: FakeMedplum, clock: Clock
) -> None:
    (result,) = save(api, bp(pulse=71))
    clock.now += timedelta(minutes=9)

    response = api.delete(f"/v1/readings/{result['reading']['id']}")

    assert response.status_code == 204
    assert {o["status"] for o in fake.observations.values()} == {"entered-in-error"}
    assert listed(api) == []


def test_no_delete_after_ten_minutes(api: TestClient, clock: Clock) -> None:
    (result,) = save(api, bp())
    clock.now += timedelta(minutes=10, seconds=1)

    assert listed(api)[0]["can_delete"] is False
    response = api.delete(f"/v1/readings/{result['reading']['id']}")
    assert response.status_code == 409
    assert response.json()["error"]["code"] == "delete_not_allowed"


def test_hospital_and_synced_readings_cannot_be_deleted(
    api: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    clinic = fake.add_clinic_reading(patient_id, "29463-7", 69, "kg", "2026-12-13T09:00:00+00:00")
    (synced,) = save(
        api, reading("weight", "hc-record-0009", timedelta(hours=1), "health_connect", kg=70)
    )

    assert api.delete(f"/v1/readings/{clinic}").status_code == 409
    assert api.delete(f"/v1/readings/{synced['reading']['id']}").status_code == 409


def test_another_patients_reading_is_not_found(api: TestClient, fake: FakeMedplum) -> None:
    other = fake.add_patient("MEENA-002", given="Meena")
    theirs = fake.add_clinic_reading(other, "29463-7", 55, "kg", "2026-12-13T09:00:00+00:00")

    assert api.delete(f"/v1/readings/{theirs}").status_code == 404
    assert api.delete("/v1/readings/obs-404").status_code == 404
    assert fake.observations[theirs]["status"] == "final"


def test_deleting_twice(api: TestClient) -> None:
    (result,) = save(api, bp())
    reading_id = result["reading"]["id"]

    assert api.delete(f"/v1/readings/{reading_id}").status_code == 204
    assert api.delete(f"/v1/readings/{reading_id}").status_code == 404


# ------------------------------------------------------------------ sign-in and failures


def test_readings_need_a_sign_in(api: TestClient) -> None:
    del api.headers["Authorization"]

    assert api.get("/v1/readings").status_code == 401
    assert api.get("/v1/readings/rules").status_code == 401
    assert api.post("/v1/readings", json={"readings": [bp()]}).status_code == 401


def test_staff_logins_are_refused(api: TestClient, fake: FakeMedplum) -> None:
    api.headers["Authorization"] = f"Bearer {fake.token_for('Practitioner/nurse-1')}"

    assert api.get("/v1/readings").status_code == 403


def test_an_access_policy_without_readings_gives_a_plain_error(
    api: TestClient, fake: FakeMedplum
) -> None:
    fake.policy_allows_readings = False

    response = api.post("/v1/readings", json={"readings": [bp()]})

    assert response.status_code == 502
    assert response.json()["error"]["code"] == "service_error"


def test_medplum_down(api: TestClient, fake: FakeMedplum) -> None:
    fake.down = True

    assert api.get("/v1/readings").status_code == 503


def test_not_configured(client: TestClient) -> None:
    response = client.get("/v1/readings", headers={"Authorization": "Bearer x"})

    assert response.status_code == 503


def test_logs_never_contain_values_devices_or_ids(
    fake: FakeMedplum, clock: Clock, patient_id: str, capsys: pytest.CaptureFixture[str]
) -> None:
    app = create_app(configured_settings(), medplum_transport=fake.transport(), now=clock)
    with TestClient(app) as client:
        client.headers["Authorization"] = f"Bearer {fake.token_for(f'Patient/{patient_id}')}"
        (result,) = client.post(
            "/v1/readings", json={"readings": [bp(systolic=187, diastolic=113, device="Omron")]}
        ).json()["results"]
        client.get("/v1/readings")
        client.delete(f"/v1/readings/{result['reading']['id']}")

    output = capsys.readouterr().out
    assert "Readings received" in output
    assert "Reading deleted" in output
    for secret in ("Omron", "typed-0001", patient_id, result["reading"]["id"]):
        assert secret not in output
    # Short numbers can appear by chance inside a random request id, time or duration, so the
    # values are checked in every other field.
    fields = [
        f"{key}={value}"
        for line in output.splitlines()
        if line.startswith("{")
        for key, value in json.loads(line).items()
        if key not in {"request_id", "time", "duration_ms"}
    ]
    assert fields
    for value in ("187", "113"):
        assert not [field for field in fields if value in field]
