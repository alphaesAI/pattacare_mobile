"""Patient sign-in, end to end through the API, against the stand-in Medplum."""

import asyncio
import json

import pytest
from fastapi.testclient import TestClient

from pattacare_mobile.auth.service import AuthService
from pattacare_mobile.main import create_app
from pattacare_mobile.medplum.factory import build_medplum_client
from tests.conftest import configured_settings
from tests.fake_medplum import FakeMedplum

MRN = "ARUNAI-001"
PASSWORD = "sunny morning walk"


def issue_code(fake: FakeMedplum, mrn: str = MRN) -> str:
    """What the staff command does, against the stand-in."""

    async def run() -> str:
        medplum = build_medplum_client(configured_settings(), fake.transport())
        try:
            return (await AuthService(configured_settings(), medplum).issue_code(mrn)).code
        finally:
            await medplum.aclose()

    return asyncio.run(run())


def activate(client: TestClient, code: str, password: str = PASSWORD, mrn: str = MRN):  # type: ignore[no-untyped-def]
    return client.post("/v1/auth/activate", json={"mrn": mrn, "code": code, "password": password})


def login(client: TestClient, password: str = PASSWORD, mrn: str = MRN):  # type: ignore[no-untyped-def]
    return client.post("/v1/auth/login", json={"mrn": mrn, "password": password})


def error_code(response) -> str:  # type: ignore[no-untyped-def]
    return str(response.json()["error"]["code"])


def only_task(fake: FakeMedplum) -> dict:  # type: ignore[type-arg]
    (task,) = fake.tasks.values()
    return task


@pytest.fixture
def patient_id(fake: FakeMedplum) -> str:
    return fake.add_patient(MRN)


# ------------------------------------------------------------------ activation


def test_activation_creates_the_login_and_signs_the_patient_in(
    signin_client: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    code = issue_code(fake)

    response = activate(signin_client, code)

    assert response.status_code == 200
    body = response.json()
    assert set(body) == {"access_token", "refresh_token", "token_type", "expires_in"}
    assert body["token_type"] == "Bearer"
    me = signin_client.get("/v1/me", headers={"Authorization": f"Bearer {body['access_token']}"})
    assert me.json() == {"patient_id": patient_id, "name": "Ravi Kumar", "mrn": MRN}
    assert only_task(fake)["status"] == "completed"


def test_the_invite_links_the_existing_patient_and_limits_them_to_their_records(
    signin_client: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    activate(signin_client, issue_code(fake))

    (invite,) = fake.invites
    assert invite["email"] == f"patient-{patient_id}@patients.pattacare.com"
    assert invite["sendEmail"] is False
    assert invite["membership"]["profile"] == {"reference": f"Patient/{patient_id}"}
    (access,) = invite["membership"]["access"]
    assert access["policy"] == {"reference": "AccessPolicy/patient-policy"}
    assert access["parameter"] == [
        {"name": "patient", "valueReference": {"reference": f"Patient/{patient_id}"}}
    ]


def test_the_code_works_only_once(
    signin_client: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    code = issue_code(fake)
    assert activate(signin_client, code).status_code == 200

    again = activate(signin_client, code, password="another good password")

    assert again.status_code == 401
    assert error_code(again) == "wrong_details"


def test_a_code_may_be_typed_in_lower_case(
    signin_client: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    code = issue_code(fake).lower().replace("-", " ")

    assert activate(signin_client, code, mrn=" ARUNAI-001 ").status_code == 200


def test_wrong_codes_are_counted_and_the_fifth_cancels_the_code(
    signin_client: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    code = issue_code(fake)
    for attempt in range(1, 6):
        response = activate(signin_client, "AAAA-AAAA")
        assert response.status_code == 401
        assert error_code(response) == "wrong_details"
        if attempt < 5:
            assert only_task(fake)["status"] == "requested"

    assert only_task(fake)["status"] == "cancelled"
    assert activate(signin_client, code).status_code == 401


def test_a_new_code_replaces_the_old_one(
    signin_client: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    old = issue_code(fake)
    new = issue_code(fake)

    assert activate(signin_client, old).status_code == 401
    assert activate(signin_client, new).status_code == 200


def test_unknown_mrn_and_wrong_code_get_the_same_answer(
    signin_client: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    issue_code(fake)

    unknown = activate(signin_client, "AAAA-AAAA", mrn="NOBODY-9")
    wrong = activate(signin_client, "AAAA-AAAA")

    assert unknown.status_code == wrong.status_code == 401
    assert unknown.json() == wrong.json()


def test_a_weak_password_is_refused_before_the_code_is_used(
    signin_client: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    code = issue_code(fake)

    response = activate(signin_client, code, password="short")

    assert response.status_code == 422
    assert error_code(response) == "password_not_allowed"
    assert "at least 8" in response.json()["error"]["message"]
    assert fake.invites == []
    assert activate(signin_client, code).status_code == 200


def test_a_leaked_password_is_refused_and_the_code_still_works(
    signin_client: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    code = issue_code(fake)

    response = activate(signin_client, code, password="password123")

    assert response.status_code == 422
    assert error_code(response) == "password_not_allowed"
    assert only_task(fake)["status"] == "requested"
    assert activate(signin_client, code).status_code == 200


# ------------------------------------------------------------------ sign-in


@pytest.fixture
def activated(signin_client: TestClient, fake: FakeMedplum, patient_id: str) -> None:
    assert activate(signin_client, issue_code(fake)).status_code == 200


@pytest.mark.usefixtures("activated")
def test_sign_in_with_mrn_and_password(signin_client: TestClient) -> None:
    response = login(signin_client, mrn="ARUNAI-001")

    assert response.status_code == 200
    assert response.json()["access_token"]


@pytest.mark.usefixtures("activated")
def test_the_mrn_must_be_typed_with_the_same_capital_letters(signin_client: TestClient) -> None:
    response = login(signin_client, mrn="arunai-001")

    assert response.status_code == 401


def test_mrns_that_differ_only_in_capitals_are_different_patients(
    signin_client: TestClient, fake: FakeMedplum
) -> None:
    small = fake.add_patient("abc123456", given="Manual")
    capitals = fake.add_patient("ABC123456", given="Demo")
    assert (
        activate(signin_client, issue_code(fake, "abc123456"), mrn="abc123456").status_code == 200
    )
    assert (
        activate(
            signin_client, issue_code(fake, "ABC123456"), "another long password", "ABC123456"
        ).status_code
        == 200
    )

    emails = {
        invite["membership"]["profile"]["reference"]: invite["email"] for invite in fake.invites
    }
    assert emails[f"Patient/{small}"] != emails[f"Patient/{capitals}"]
    assert login(signin_client, mrn="abc123456").status_code == 200
    assert login(signin_client, "another long password", "ABC123456").status_code == 200
    assert login(signin_client, mrn="ABC123456").status_code == 401


@pytest.mark.usefixtures("activated")
def test_wrong_password_and_unknown_mrn_get_the_same_answer(signin_client: TestClient) -> None:
    wrong = login(signin_client, password="not my password")
    unknown = login(signin_client, mrn="NOBODY-9")

    assert wrong.status_code == unknown.status_code == 401
    assert wrong.json() == unknown.json()


@pytest.mark.usefixtures("activated")
def test_five_wrong_passwords_lock_the_account(signin_client: TestClient) -> None:
    for _ in range(4):
        assert login(signin_client, password="not my password").status_code == 401

    fifth = login(signin_client, password="not my password")
    assert fifth.status_code == 429
    assert error_code(fifth) == "account_locked"
    assert "15 minutes" in fifth.json()["error"]["message"]
    assert int(fifth.headers["Retry-After"]) == 900

    # Even the right password is refused while locked, without asking Medplum.
    assert login(signin_client).status_code == 429


@pytest.mark.usefixtures("activated")
def test_a_lock_on_one_mrn_does_not_affect_another(
    signin_client: TestClient, fake: FakeMedplum
) -> None:
    fake.add_patient("MEENA-002", given="Meena", family="S")
    assert (
        activate(signin_client, issue_code(fake, "MEENA-002"), mrn="MEENA-002").status_code == 200
    )
    for _ in range(5):
        login(signin_client, password="not my password")

    assert login(signin_client, mrn="MEENA-002").status_code == 200


# ------------------------------------------------------------------ forgotten password

NEW_PASSWORD = "quiet evening river"


@pytest.mark.usefixtures("activated")
def test_a_new_code_resets_a_forgotten_password(
    signin_client: TestClient, fake: FakeMedplum
) -> None:
    response = activate(signin_client, issue_code(fake), password=NEW_PASSWORD)

    assert response.status_code == 200
    assert response.json()["access_token"]
    assert login(signin_client, password=NEW_PASSWORD).status_code == 200
    assert login(signin_client).status_code == 401


@pytest.mark.usefixtures("activated")
def test_a_reset_ends_the_sign_ins_on_other_phones(
    signin_client: TestClient, fake: FakeMedplum
) -> None:
    old_phone = login(signin_client).json()

    assert activate(signin_client, issue_code(fake), password=NEW_PASSWORD).status_code == 200

    headers = {"Authorization": f"Bearer {old_phone['access_token']}"}
    assert signin_client.get("/v1/me", headers=headers).status_code == 401
    refresh = signin_client.post(
        "/v1/auth/refresh", json={"refresh_token": old_phone["refresh_token"]}
    )
    assert refresh.status_code == 401


@pytest.mark.usefixtures("activated")
def test_a_leaked_password_on_reset_keeps_the_code_and_the_old_password(
    signin_client: TestClient, fake: FakeMedplum
) -> None:
    code = issue_code(fake)
    reset_task = next(t for t in fake.tasks.values() if t["status"] == "requested")

    response = activate(signin_client, code, password="password123")

    assert response.status_code == 422
    assert error_code(response) == "password_not_allowed"
    assert reset_task["status"] == "requested"
    assert login(signin_client).status_code == 200
    assert activate(signin_client, code, password=NEW_PASSWORD).status_code == 200


@pytest.mark.usefixtures("activated")
def test_a_reset_code_works_only_once(signin_client: TestClient, fake: FakeMedplum) -> None:
    code = issue_code(fake)
    assert activate(signin_client, code, password=NEW_PASSWORD).status_code == 200

    again = activate(signin_client, code, password="another fresh password")

    assert again.status_code == 401
    assert login(signin_client, password=NEW_PASSWORD).status_code == 200


def test_first_setup_also_sets_the_password_directly(
    signin_client: TestClient, fake: FakeMedplum, patient_id: str
) -> None:
    """One path for first setup and reset, so both are tested the same way."""
    assert activate(signin_client, issue_code(fake)).status_code == 200

    assert len(fake.password_sets) == 1


# ------------------------------------------------------------------ staying signed in, signing out


@pytest.mark.usefixtures("activated")
def test_refresh_gives_new_tokens_and_the_old_refresh_token_stops_working(
    signin_client: TestClient,
) -> None:
    first = login(signin_client).json()

    renewed = signin_client.post("/v1/auth/refresh", json={"refresh_token": first["refresh_token"]})
    reused = signin_client.post("/v1/auth/refresh", json={"refresh_token": first["refresh_token"]})

    assert renewed.status_code == 200
    assert renewed.json()["access_token"] != first["access_token"]
    assert reused.status_code == 401
    assert error_code(reused) == "session_expired"


@pytest.mark.usefixtures("activated")
def test_sign_out_ends_the_session(signin_client: TestClient) -> None:
    tokens = login(signin_client).json()
    headers = {"Authorization": f"Bearer {tokens['access_token']}"}

    assert signin_client.post("/v1/auth/logout", headers=headers).status_code == 204
    assert signin_client.get("/v1/me", headers=headers).status_code == 401
    refresh = signin_client.post(
        "/v1/auth/refresh", json={"refresh_token": tokens["refresh_token"]}
    )
    assert refresh.status_code == 401
    # Signing out twice is fine.
    assert signin_client.post("/v1/auth/logout", headers=headers).status_code == 204


def test_me_needs_a_token(signin_client: TestClient) -> None:
    response = signin_client.get("/v1/me")

    assert response.status_code == 401
    assert error_code(response) == "not_signed_in"
    assert response.headers["WWW-Authenticate"] == "Bearer"


def test_staff_tokens_are_refused(signin_client: TestClient, fake: FakeMedplum) -> None:
    token = fake.token_for("Practitioner/nurse-1")

    response = signin_client.get("/v1/me", headers={"Authorization": f"Bearer {token}"})

    assert response.status_code == 403
    assert error_code(response) == "not_a_patient"


# ------------------------------------------------------------------ failures and safety


@pytest.mark.usefixtures("activated")
def test_medplum_down_gives_a_plain_try_later_message(
    signin_client: TestClient, fake: FakeMedplum
) -> None:
    fake.down = True

    response = login(signin_client)

    assert response.status_code == 503
    assert error_code(response) == "service_unavailable"
    assert "Retry-After" in response.headers
    assert "Connect" not in response.text


@pytest.mark.usefixtures("activated")
def test_medplum_rate_limit_gives_a_plain_try_later_message(
    signin_client: TestClient, fake: FakeMedplum
) -> None:
    fake.rate_limited = True

    assert login(signin_client).status_code == 503


def test_sign_in_answers_503_when_medplum_is_not_configured(client: TestClient) -> None:
    response = client.post("/v1/auth/login", json={"mrn": MRN, "password": PASSWORD})

    assert response.status_code == 503
    assert error_code(response) == "not_configured"


def test_too_many_requests_from_one_address_are_refused(fake: FakeMedplum) -> None:
    app = create_app(
        configured_settings(auth_requests_per_ip_per_minute=3),
        medplum_transport=fake.transport(),
    )
    with TestClient(app) as client:
        answers = [login(client).status_code for _ in range(4)]

    assert answers == [401, 401, 401, 429]


def test_bad_requests_never_echo_the_password(signin_client: TestClient) -> None:
    response = signin_client.post(
        "/v1/auth/login", json={"mrn": ["not", "a", "string"], "password": "my-secret-pass"}
    )

    assert response.status_code == 422
    assert error_code(response) == "invalid_request"
    assert "my-secret-pass" not in response.text


def test_logs_never_contain_the_mrn_code_password_or_tokens(
    fake: FakeMedplum, capsys: pytest.CaptureFixture[str]
) -> None:
    fake.add_patient(MRN)
    app = create_app(configured_settings(), medplum_transport=fake.transport())
    with TestClient(app) as client:
        code = issue_code(fake)
        activate(client, "AAAA-AAAA")
        tokens = activate(client, code).json()
        login(client, password="not my password")
        login(client)
        client.get("/v1/me", headers={"Authorization": f"Bearer {tokens['access_token']}"})

    output = capsys.readouterr().out
    assert output.strip()
    for secret in (
        MRN,
        MRN.lower(),
        code,
        code.replace("-", ""),
        PASSWORD,
        tokens["access_token"],
        tokens["refresh_token"],
        "@patients.pattacare.com",
    ):
        assert secret not in output
    for line in output.splitlines():
        if line.startswith("{"):
            json.loads(line)
