"""The daily check-in, end to end through the API, against stand-ins for Medplum and the main
PattaCare system."""

import uuid
from collections.abc import Iterator
from typing import Any

import pytest
from fastapi.testclient import TestClient

from pattacare_mobile.checkin.cards import CHECKIN_ID_SYSTEM, NOT_KNOWN, NOT_SURE
from pattacare_mobile.checkin.service import RECEIVED
from pattacare_mobile.main import create_app
from tests.conftest import configured_settings
from tests.fake_main_system import MAIN_KEY, FakeMainSystem
from tests.fake_medplum import FakeMedplum

GOOD = {"PAIN_LEVEL": 3, "PAIN_WORSENING": False, "FEVER": False}


def settings(**overrides: Any):  # type: ignore[no-untyped-def]
    values = {"main_api_base_url": "https://main.test/", "main_api_key": MAIN_KEY, **overrides}
    return configured_settings(**values)


@pytest.fixture
def main() -> FakeMainSystem:
    return FakeMainSystem()


@pytest.fixture
def patient_id(fake: FakeMedplum, main: FakeMainSystem) -> str:
    patient_id = fake.add_patient("ARUNAI-001")
    main.enrol(patient_id)
    return patient_id


@pytest.fixture
def api(fake: FakeMedplum, main: FakeMainSystem, patient_id: str) -> Iterator[TestClient]:
    app = create_app(
        settings(), medplum_transport=fake.transport(), main_transport=main.transport()
    )
    with TestClient(app, raise_server_exceptions=False) as client:
        client.headers["Authorization"] = f"Bearer {fake.token_for(f'Patient/{patient_id}')}"
        yield client


def today(api: TestClient) -> dict[str, Any]:
    response = api.get("/v1/checkin/today")
    assert response.status_code == 200, response.text
    return dict(response.json())


def send(api: TestClient, answers: dict[str, Any], **extra: Any):  # type: ignore[no-untyped-def]
    body = {
        "checkin_id": today(api)["checkin_id"],
        "submission_id": str(uuid.uuid4()),
        "answers": answers,
        **extra,
    }
    return api.post("/v1/checkin", json=body)


# ------------------------------------------------------------------ today's check-in


def test_todays_checkin_as_a2ui_cards(api: TestClient) -> None:
    body = today(api)

    assert body["state"] == "ready"
    assert body["message"] is None
    assert len(body["checkin_id"]) == 32
    components = body["a2ui"]["createSurface"]["components"]
    assert components[0]["children"] == [
        "PAIN_LEVEL",
        "PAIN_WORSENING",
        "FEVER",
        "EATING_DRINKING_NORMALLY",
        "OTHER_CONCERNS",
        "medicines",
        "review",
    ]


def test_surgery_specific_questions_come_from_the_main_system(
    api: TestClient, main: FakeMainSystem, patient_id: str
) -> None:
    main.enrol(patient_id, whipple=True)

    children = today(api)["a2ui"]["createSurface"]["components"][0]["children"]

    assert children[-5:] == ["DRAIN_COLOR", "TEMPERATURE", "HEART_RATE", "medicines", "review"]


@pytest.mark.parametrize(
    ("sent", "shown"), [(6, 6), (0, 0), (None, None), (-1, None), ("6", None), (True, None)]
)
def test_the_surgery_day_is_passed_on_or_left_out(
    api: TestClient, main: FakeMainSystem, patient_id: str, sent: Any, shown: int | None
) -> None:
    main.surgery_days[patient_id] = sent

    assert today(api)["surgery_day"] == shown

    main.done_today.add(patient_id)
    assert today(api)["surgery_day"] == shown


def test_already_done_today(api: TestClient, main: FakeMainSystem, patient_id: str) -> None:
    main.done_today.add(patient_id)

    body = today(api)

    assert body["state"] == "done"
    assert body["a2ui"] is None
    assert body["message"] == "You have already done today's check-in. Thank you."


def test_no_checkin_for_this_patient(api: TestClient, main: FakeMainSystem) -> None:
    main.questionnaires.clear()

    body = today(api)

    assert body["state"] == "none"
    assert body["a2ui"] is None


def test_a_question_the_app_cannot_show_means_no_checkin_in_the_app(
    api: TestClient, main: FakeMainSystem, patient_id: str
) -> None:
    main.questionnaires[patient_id]["item"].append(
        {"linkId": "WOUND_PHOTO", "text": "Photo of the wound", "type": "attachment"}
    )

    body = today(api)

    assert body["state"] == "unavailable"
    assert body["a2ui"] is None
    assert "call the hospital" in body["message"]


# ------------------------------------------------------------------ sending


def test_send_answers(api: TestClient, main: FakeMainSystem, patient_id: str) -> None:
    response = send(api, {**GOOD, "EATING_DRINKING_NORMALLY": NOT_SURE, "OTHER_CONCERNS": "Tired"})

    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "received"
    assert body["message"] == RECEIVED
    (saved,) = main.saved.values()
    sent = saved["response"]
    assert sent["resourceType"] == "QuestionnaireResponse"
    assert sent["status"] == "completed"
    assert sent["subject"] == sent["author"] == {"reference": f"Patient/{patient_id}"}
    assert sent["questionnaire"] == "https://pattacare.com/Questionnaire/LAP_CHOLE_DAILY|1.0"
    items = {i["linkId"]: i for i in sent["item"]}
    assert items["PAIN_LEVEL"]["answer"] == [{"valueInteger": 3}]
    assert items["EATING_DRINKING_NORMALLY"]["extension"] == [NOT_KNOWN]
    assert items["OTHER_CONCERNS"]["answer"] == [{"valueString": "Tired"}]
    assert today(api)["state"] == "done"


def test_sending_twice_saves_once(api: TestClient, main: FakeMainSystem) -> None:
    body = {
        "checkin_id": today(api)["checkin_id"],
        "submission_id": "phone-made-id-0001",
        "answers": GOOD,
    }

    first = api.post("/v1/checkin", json=body)
    # The reply was lost; the phone sends the same check-in again.
    main.done_today.clear()
    second = api.post("/v1/checkin", json=body)

    assert first.status_code == second.status_code == 200
    assert first.json() == second.json()
    assert len(main.saved) == 1


def test_the_same_submission_id_with_other_answers(api: TestClient, main: FakeMainSystem) -> None:
    body = {
        "checkin_id": today(api)["checkin_id"],
        "submission_id": "phone-made-id-0001",
        "answers": GOOD,
    }
    api.post("/v1/checkin", json=body)
    main.done_today.clear()

    response = api.post("/v1/checkin", json={**body, "answers": {**GOOD, "FEVER": True}})

    assert response.status_code == 409
    assert response.json()["error"]["code"] == "already_used"


def test_required_answers_missing(api: TestClient, main: FakeMainSystem) -> None:
    response = send(api, {"PAIN_LEVEL": 3})

    assert response.status_code == 422
    assert response.json()["error"]["code"] == "answers_missing"
    assert "PAIN" not in response.json()["error"]["message"]
    assert main.saved == {}


@pytest.mark.parametrize(
    "answers",
    [
        {**GOOD, "PAIN_LEVEL": 12},
        {**GOOD, "FEVER": "yes"},
        {**GOOD, "PAIN_LEVEL": NOT_SURE},
        {**GOOD, "NOT_ASKED": True},
    ],
)
def test_answers_that_do_not_fit_the_cards(
    api: TestClient, main: FakeMainSystem, answers: dict[str, Any]
) -> None:
    response = send(api, answers)

    assert response.status_code == 422
    assert response.json()["error"]["code"] == "invalid_answer"
    assert main.saved == {}


def test_questions_changed_after_the_app_loaded_them(
    api: TestClient, main: FakeMainSystem, patient_id: str
) -> None:
    loaded = today(api)["checkin_id"]
    main.enrol(patient_id, whipple=True)

    response = api.post(
        "/v1/checkin",
        json={"checkin_id": loaded, "submission_id": str(uuid.uuid4()), "answers": GOOD},
    )

    assert response.status_code == 409
    assert response.json()["error"]["code"] == "questions_changed"


def test_not_saved_is_never_reported_as_received(api: TestClient, main: FakeMainSystem) -> None:
    main.cannot_save = True

    response = send(api, GOOD)

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "not_saved"
    assert "was not saved" in response.json()["error"]["message"]


@pytest.mark.parametrize(
    "change",
    [
        {"checkin_id": "not-a-fingerprint"},
        {"submission_id": "short"},
        {"submission_id": "has spaces in it, not allowed"},
        {"answers": {f"Q{i}": True for i in range(51)}},
    ],
)
def test_badly_formed_requests(api: TestClient, change: dict[str, Any]) -> None:
    body = {"checkin_id": "0" * 32, "submission_id": str(uuid.uuid4()), "answers": GOOD, **change}

    assert api.post("/v1/checkin", json=body).status_code == 422


# ------------------------------------------------------------------ sign-in and failures


def test_checkin_needs_a_sign_in(api: TestClient) -> None:
    del api.headers["Authorization"]

    assert api.get("/v1/checkin/today").status_code == 401


def test_staff_logins_are_refused(api: TestClient, fake: FakeMedplum) -> None:
    api.headers["Authorization"] = f"Bearer {fake.token_for('Practitioner/nurse-1')}"

    assert api.get("/v1/checkin/today").status_code == 403


def test_main_system_down(api: TestClient, main: FakeMainSystem) -> None:
    main.down = True

    response = api.get("/v1/checkin/today")

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "service_unavailable"


def test_main_system_down_while_sending(api: TestClient, main: FakeMainSystem) -> None:
    loaded = today(api)["checkin_id"]
    main.down = True

    response = api.post(
        "/v1/checkin",
        json={"checkin_id": loaded, "submission_id": str(uuid.uuid4()), "answers": GOOD},
    )

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "not_saved"


def test_a_wrong_backend_key_gives_a_plain_error(
    fake: FakeMedplum, main: FakeMainSystem, patient_id: str
) -> None:
    app = create_app(
        settings(main_api_key="a-wrong-key-that-is-long-enough-0123456789"),
        medplum_transport=fake.transport(),
        main_transport=main.transport(),
    )
    with TestClient(app, raise_server_exceptions=False) as client:
        client.headers["Authorization"] = f"Bearer {fake.token_for(f'Patient/{patient_id}')}"
        response = client.get("/v1/checkin/today")

    assert response.status_code == 502
    assert response.json()["error"]["code"] == "service_error"


def test_not_configured(fake: FakeMedplum, patient_id: str) -> None:
    app = create_app(configured_settings(), medplum_transport=fake.transport())
    with TestClient(app, raise_server_exceptions=False) as client:
        client.headers["Authorization"] = f"Bearer {fake.token_for(f'Patient/{patient_id}')}"
        response = client.get("/v1/checkin/today")

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "not_configured"


def test_the_backend_key_is_sent_and_never_logged(
    fake: FakeMedplum, main: FakeMainSystem, patient_id: str, capsys: pytest.CaptureFixture[str]
) -> None:
    app = create_app(
        settings(), medplum_transport=fake.transport(), main_transport=main.transport()
    )
    with TestClient(app) as client:
        client.headers["Authorization"] = f"Bearer {fake.token_for(f'Patient/{patient_id}')}"
        loaded = client.get("/v1/checkin/today").json()["checkin_id"]
        client.post(
            "/v1/checkin",
            json={
                "checkin_id": loaded,
                "submission_id": "phone-made-id-0002",
                "answers": {**GOOD, "OTHER_CONCERNS": "Wound is leaking"},
            },
        )

    output = capsys.readouterr().out
    assert "Check-in handed over and saved" in output
    for secret in (MAIN_KEY, patient_id, "Wound is leaking", "phone-made-id-0002", "PAIN_LEVEL"):
        assert secret not in output


# ------------------------------------------------------------------ pain map and wound photo


def test_the_pain_map_and_the_photo_in_a_sent_checkin(
    api: TestClient, main: FakeMainSystem, patient_id: str
) -> None:
    main.enrol(patient_id, pictures=True)
    submission = str(uuid.uuid4())
    answers = {
        **GOOD,
        "PAIN_LOCATION": ["shoulder_right", "belly_upper_middle"],
        "WOUND_ISSUES": True,
        "WOUND_PHOTO": "photo",
    }

    response = send(api, answers, submission_id=submission)

    assert response.status_code == 200, response.text
    saved = main.saved[submission]["response"]
    # The photo arrives later and names this ID.
    assert saved["identifier"] == {"system": CHECKIN_ID_SYSTEM, "value": submission}
    items = {i["linkId"]: i for i in saved["item"]}
    assert items["PAIN_LOCATION"]["answer"] == [
        {"valueString": "belly_upper_middle"},
        {"valueString": "shoulder_right"},
    ]
    assert items["WOUND_PHOTO"]["extension"][0]["valueCode"] == "temp-unknown"


def test_places_are_needed_only_when_there_is_pain(
    api: TestClient, main: FakeMainSystem, patient_id: str
) -> None:
    main.enrol(patient_id, pictures=True)
    answers = {**GOOD, "WOUND_ISSUES": False}

    assert send(api, answers).json()["error"]["code"] == "answers_missing"
    assert send(api, {**answers, "PAIN_LEVEL": 0}).status_code == 200
