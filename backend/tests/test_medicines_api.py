"""Medicines, end to end through the API, against the stand-in Medplum, with a test clock."""

from collections.abc import Iterator
from datetime import UTC, datetime, timedelta
from typing import Any
from zoneinfo import ZoneInfo

import httpx2
import pytest
from fastapi.testclient import TestClient

from pattacare_mobile.main import create_app
from pattacare_mobile.medicines.service import DOSE_SYSTEM, SCHEDULED_TIME_URL
from tests.conftest import configured_settings
from tests.fake_medplum import FakeMedplum

IST = ZoneInfo("Asia/Kolkata")
MORNING_AND_NIGHT = {"repeat": {"timeOfDay": ["08:00:00", "20:00:00"]}}


class Clock:
    def __init__(self) -> None:
        self.set(7, 0)

    def set(self, hour: int, minute: int = 0, day: int = 13) -> None:
        self.now = datetime(2026, 12, day, hour, minute, tzinfo=IST).astimezone(UTC)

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


@pytest.fixture
def metformin(fake: FakeMedplum, patient_id: str) -> str:
    return fake.add_prescription(patient_id, name="Metformin 500 mg", timing=MORNING_AND_NIGHT)


def doses(api: TestClient) -> list[dict[str, Any]]:
    response = api.get("/v1/medicines/today")
    assert response.status_code == 200
    return list(response.json()["doses"])


def dose(api: TestClient, index: int = 0) -> dict[str, Any]:
    return doses(api)[index]


def answer(api: TestClient, dose_id: str, value: str, reason: str | None = None):  # type: ignore[no-untyped-def]
    body: dict[str, Any] = {"dose_id": dose_id, "answer": value}
    if reason:
        body["skip_reason"] = reason
    return api.post("/v1/medicines/doses", json=body)


# ------------------------------------------------------------------ medicines and today's doses


def test_the_medicine_list(api: TestClient, fake: FakeMedplum, patient_id: str) -> None:
    fake.add_prescription(patient_id, name="Metformin 500 mg", timing=MORNING_AND_NIGHT)
    fake.add_prescription(patient_id, name="Antacid syrup", as_needed=True, dose=(10, "ml"))
    fake.add_prescription(patient_id, name="Stopped medicine", status="stopped")

    response = api.get("/v1/medicines")

    assert response.status_code == 200
    body = response.json()
    assert body["timezone"] == "Asia/Kolkata"
    assert [
        (m["name"], m["dose"], m["times"], m["reminders"], m["as_needed"])
        for m in body["medicines"]
    ] == [
        ("Antacid syrup", "10 ml", [], False, True),
        ("Metformin 500 mg", "1 tablet", ["08:00", "20:00"], True, False),
    ]


@pytest.mark.usefixtures("metformin")
def test_todays_doses_change_status_over_the_day(api: TestClient, clock: Clock) -> None:
    clock.set(7, 0)
    assert [d["status"] for d in doses(api)] == ["upcoming", "upcoming"]

    clock.set(8, 30)
    assert [d["status"] for d in doses(api)] == ["due", "upcoming"]

    clock.set(9, 0)
    assert [d["status"] for d in doses(api)] == ["missed", "upcoming"]

    first = dose(api)
    assert first["time"] == "2026-12-13T08:00:00+05:30"
    assert first["can_answer"] is True


def test_another_patients_medicines_are_never_shown(
    api: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    other = fake.add_patient("MEENA-002", given="Meena")
    fake.add_prescription(other, name="Not yours", timing=MORNING_AND_NIGHT)

    assert api.get("/v1/medicines").json()["medicines"] == []
    assert doses(api) == []


# ------------------------------------------------------------------ taken and skipped


@pytest.mark.usefixtures("metformin")
def test_taken_on_time(api: TestClient, clock: Clock, fake: FakeMedplum, patient_id: str) -> None:
    clock.set(8, 10)
    morning = dose(api)

    response = answer(api, morning["dose_id"], "taken")

    assert response.status_code == 200
    assert response.json()["status"] == "taken"
    assert response.json()["can_undo"] is True
    (record,) = fake.administrations.values()
    assert record["status"] == "completed"
    assert record["subject"] == {"reference": f"Patient/{patient_id}"}
    assert record["performer"] == [{"actor": {"reference": f"Patient/{patient_id}"}}]
    assert record["request"] == {"reference": "MedicationRequest/mr-1"}
    assert record["medicationCodeableConcept"] == {"text": "Metformin 500 mg"}
    assert record["identifier"] == [{"system": DOSE_SYSTEM, "value": morning["dose_id"]}]
    assert record["extension"] == [
        {"url": SCHEDULED_TIME_URL, "valueDateTime": "2026-12-13T08:00:00+05:30"}
    ]
    assert dose(api)["status"] == "taken"


@pytest.mark.usefixtures("metformin")
def test_taken_after_the_hour_is_taken_late(api: TestClient, clock: Clock) -> None:
    clock.set(15, 0)
    morning = dose(api)
    assert morning["status"] == "missed"

    response = answer(api, morning["dose_id"], "taken")

    assert response.json()["status"] == "taken_late"


@pytest.mark.usefixtures("metformin")
def test_skipped_with_a_reason(api: TestClient, clock: Clock, fake: FakeMedplum) -> None:
    clock.set(8, 5)

    response = answer(api, dose(api)["dose_id"], "skipped", "ran_out")

    assert response.json()["status"] == "skipped"
    assert response.json()["skip_reason"] == "ran_out"
    (record,) = fake.administrations.values()
    assert record["status"] == "not-done"
    assert record["statusReason"][0]["text"] == "Ran out"


@pytest.mark.usefixtures("metformin")
def test_skipped_without_a_reason(api: TestClient, clock: Clock) -> None:
    clock.set(8, 5)

    response = answer(api, dose(api)["dose_id"], "skipped")

    assert response.json()["skip_reason"] is None


@pytest.mark.usefixtures("metformin")
def test_a_reason_is_only_for_skipped_doses(api: TestClient, clock: Clock) -> None:
    clock.set(8, 5)

    response = answer(api, dose(api)["dose_id"], "taken", "forgot")

    assert response.status_code == 422


@pytest.mark.usefixtures("metformin")
def test_sending_the_same_answer_twice_saves_one_record(
    api: TestClient, clock: Clock, fake: FakeMedplum
) -> None:
    clock.set(8, 5)
    dose_id = dose(api)["dose_id"]

    first = answer(api, dose_id, "taken")
    second = answer(api, dose_id, "taken")

    assert first.status_code == second.status_code == 200
    assert len(fake.administrations) == 1


@pytest.mark.usefixtures("metformin")
def test_a_different_answer_needs_an_undo_first(api: TestClient, clock: Clock) -> None:
    clock.set(8, 5)
    dose_id = dose(api)["dose_id"]
    answer(api, dose_id, "taken")

    response = answer(api, dose_id, "skipped")

    assert response.status_code == 409
    assert response.json()["error"]["code"] == "already_answered"


@pytest.mark.usefixtures("metformin")
def test_two_phones_answering_differently_at_once(
    api: TestClient, clock: Clock, fake: FakeMedplum, monkeypatch: pytest.MonkeyPatch
) -> None:
    clock.set(8, 5)
    dose_id = dose(api)["dose_id"]
    answer(api, dose_id, "taken")
    # The other phone read the dose before this answer was saved.
    monkeypatch.setattr(
        fake,
        "_search_administrations",
        lambda request, profile: httpx2.Response(200, json={"resourceType": "Bundle"}),
    )

    response = answer(api, dose_id, "skipped")

    assert response.status_code == 409
    assert len(fake.administrations) == 1


@pytest.mark.usefixtures("metformin")
def test_too_early(api: TestClient, clock: Clock) -> None:
    clock.set(7, 0)
    night = dose(api, 1)
    assert night["can_answer"] is False

    response = answer(api, night["dose_id"], "taken")

    assert response.status_code == 422
    assert response.json()["error"]["message"] == "This dose can be recorded from 18:00."


@pytest.mark.usefixtures("metformin")
def test_two_hours_early_is_allowed(api: TestClient, clock: Clock) -> None:
    clock.set(18, 0)

    assert answer(api, dose(api, 1)["dose_id"], "taken").json()["status"] == "taken"


@pytest.mark.usefixtures("metformin")
def test_yesterdays_dose_cannot_be_answered_today(api: TestClient, clock: Clock) -> None:
    clock.set(23, 0, day=12)
    yesterday = dose(api, 1)["dose_id"]
    clock.set(7, 0)

    response = answer(api, yesterday, "taken")

    assert response.status_code == 404
    assert response.json()["error"]["code"] == "dose_not_found"


# ------------------------------------------------------------------ answers that arrive later


def ist(hour: int, minute: int = 0, day: int = 13) -> str:
    return datetime(2026, 12, day, hour, minute, tzinfo=IST).isoformat()


def send_later(api: TestClient, dose_id: str, answered_at: str, value: str = "taken"):  # type: ignore[no-untyped-def]
    body = {"dose_id": dose_id, "answer": value, "answered_at": answered_at}
    return api.post("/v1/medicines/doses", json=body)


@pytest.mark.usefixtures("metformin")
def test_an_answer_sent_later_keeps_the_time_of_the_tap(
    api: TestClient, clock: Clock, fake: FakeMedplum
) -> None:
    dose_id = dose(api, 1)["dose_id"]
    clock.set(22, 30)

    body = send_later(api, dose_id, ist(20, 5)).json()

    assert body["status"] == "taken"
    assert datetime.fromisoformat(body["answered_at"]) == datetime.fromisoformat(ist(20, 5))
    [record] = list(fake.administrations.values())
    assert record["effectiveDateTime"] == "2026-12-13T14:35:00+00:00"
    assert dose(api, 1)["status"] == "taken"
    # The minutes to undo count from the tap.
    assert body["can_undo"] is False


@pytest.mark.usefixtures("metformin")
def test_an_answer_may_arrive_after_midnight(
    api: TestClient, clock: Clock, fake: FakeMedplum
) -> None:
    dose_id = dose(api, 1)["dose_id"]
    clock.set(7, 0, day=15)

    for _ in range(2):  # sent twice: still one record
        response = send_later(api, dose_id, ist(21, 30))
        assert response.status_code == 200
        assert response.json()["status"] == "taken_late"

    assert len(fake.administrations) == 1
    assert send_later(api, dose_id, ist(21, 30), "skipped").status_code == 409
    # It does not count for the new day.
    assert {d["status"] for d in doses(api)} == {"upcoming"}


@pytest.mark.usefixtures("metformin")
def test_the_tap_must_be_on_the_day_of_the_dose(api: TestClient, clock: Clock) -> None:
    dose_id = dose(api, 1)["dose_id"]
    clock.set(9, 0, day=14)

    response = send_later(api, dose_id, ist(8, 0, day=14))

    assert response.status_code == 404


@pytest.mark.usefixtures("metformin")
def test_the_tap_must_not_be_too_early(api: TestClient, clock: Clock) -> None:
    dose_id = dose(api, 1)["dose_id"]
    clock.set(20, 30)

    response = send_later(api, dose_id, ist(17, 59))

    assert response.status_code == 422
    assert response.json()["error"]["code"] == "too_early"


@pytest.mark.usefixtures("metformin")
def test_an_answer_older_than_three_days_is_refused(
    api: TestClient, clock: Clock, fake: FakeMedplum
) -> None:
    dose_id = dose(api)["dose_id"]

    clock.set(8, 6, day=16)
    response = send_later(api, dose_id, ist(8, 5))
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "answer_too_old"
    assert not fake.administrations

    clock.set(8, 5, day=16)
    assert send_later(api, dose_id, ist(8, 5)).status_code == 200


@pytest.mark.usefixtures("metformin")
def test_a_phone_clock_that_is_ahead_uses_the_time_of_arrival(
    api: TestClient, clock: Clock
) -> None:
    dose_id = dose(api)["dose_id"]
    clock.set(8, 10)

    body = send_later(api, dose_id, ist(8, 40)).json()

    assert datetime.fromisoformat(body["answered_at"]) == datetime.fromisoformat(ist(8, 10))


@pytest.mark.usefixtures("metformin")
def test_the_time_of_the_tap_needs_a_time_zone(api: TestClient, clock: Clock) -> None:
    dose_id = dose(api)["dose_id"]
    clock.set(8, 10)

    assert send_later(api, dose_id, "2026-12-13T08:05:00").status_code == 422


def test_another_patients_dose_is_not_found(
    api: TestClient, clock: Clock, fake: FakeMedplum
) -> None:
    other = fake.add_patient("MEENA-002", given="Meena")
    other_request = fake.add_prescription(other, timing=MORNING_AND_NIGHT)
    clock.set(8, 5)

    response = answer(api, f"{other_request}_202612130230", "taken")

    assert response.status_code == 404
    assert fake.administrations == {}


@pytest.mark.parametrize("dose_id", ["mr-1", "mr-1_2026", "../x_202612130230", "a b_202612130230"])
def test_impossible_dose_ids_are_refused(api: TestClient, dose_id: str) -> None:
    assert answer(api, dose_id, "taken").status_code == 422


# ------------------------------------------------------------------ undo


@pytest.mark.usefixtures("metformin")
def test_undo_within_ten_minutes(api: TestClient, clock: Clock, fake: FakeMedplum) -> None:
    clock.set(8, 5)
    dose_id = dose(api)["dose_id"]
    answer(api, dose_id, "taken")
    clock.set(8, 15)

    response = api.delete(f"/v1/medicines/doses/{dose_id}/answer")

    assert response.status_code == 200
    assert response.json()["status"] == "due"
    assert response.json()["can_answer"] is True
    (record,) = fake.administrations.values()
    assert record["status"] == "entered-in-error"
    assert record["identifier"][0]["system"] != DOSE_SYSTEM

    again = answer(api, dose_id, "skipped", "unwell")
    assert again.json()["status"] == "skipped"
    assert len(fake.administrations) == 2


@pytest.mark.usefixtures("metformin")
def test_no_undo_after_ten_minutes(api: TestClient, clock: Clock) -> None:
    clock.set(8, 5)
    dose_id = dose(api)["dose_id"]
    answer(api, dose_id, "taken")
    clock.now += timedelta(minutes=10, seconds=1)

    assert dose(api)["can_undo"] is False
    response = api.delete(f"/v1/medicines/doses/{dose_id}/answer")
    assert response.status_code == 409
    assert response.json()["error"]["code"] == "undo_not_allowed"


@pytest.mark.usefixtures("metformin")
def test_nothing_to_undo(api: TestClient, clock: Clock) -> None:
    clock.set(8, 5)

    response = api.delete(f"/v1/medicines/doses/{dose(api)['dose_id']}/answer")

    assert response.status_code == 409


# ------------------------------------------------------------------ sign-in and failures


def test_medicines_need_a_sign_in(api: TestClient) -> None:
    del api.headers["Authorization"]

    assert api.get("/v1/medicines").status_code == 401


def test_an_expired_session(api: TestClient) -> None:
    api.headers["Authorization"] = "Bearer expired"

    response = api.get("/v1/medicines/today")

    assert response.status_code == 401
    assert response.json()["error"]["code"] == "session_expired"


def test_staff_logins_are_refused(api: TestClient, fake: FakeMedplum) -> None:
    api.headers["Authorization"] = f"Bearer {fake.token_for('Practitioner/nurse-1')}"

    assert api.get("/v1/medicines").status_code == 403


@pytest.mark.usefixtures("metformin")
def test_an_access_policy_without_medicines_gives_a_plain_error(
    api: TestClient, fake: FakeMedplum
) -> None:
    fake.policy_allows_medicines = False

    response = api.get("/v1/medicines")

    assert response.status_code == 502
    assert response.json()["error"]["code"] == "service_error"


def test_medplum_down(api: TestClient, fake: FakeMedplum) -> None:
    fake.down = True

    assert api.get("/v1/medicines").status_code == 503


def test_not_configured(client: TestClient) -> None:
    response = client.get("/v1/medicines", headers={"Authorization": "Bearer x"})

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "not_configured"


@pytest.mark.usefixtures("metformin")
def test_logs_never_contain_medicine_names(
    fake: FakeMedplum, clock: Clock, patient_id: str, capsys: pytest.CaptureFixture[str]
) -> None:
    app = create_app(configured_settings(), medplum_transport=fake.transport(), now=clock)
    with TestClient(app) as client:
        client.headers["Authorization"] = f"Bearer {fake.token_for(f'Patient/{patient_id}')}"
        clock.set(8, 5)
        dose_id = client.get("/v1/medicines/today").json()["doses"][0]["dose_id"]
        client.post("/v1/medicines/doses", json={"dose_id": dose_id, "answer": "taken"})
        client.delete(f"/v1/medicines/doses/{dose_id}/answer")

    output = capsys.readouterr().out
    assert "Dose answer recorded" in output
    for secret in ("Metformin", patient_id, dose_id, "mr-1"):
        assert secret not in output
