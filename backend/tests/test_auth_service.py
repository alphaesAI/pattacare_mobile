"""Sign-in service cases that need control of time or of Medplum's answers."""

from collections.abc import AsyncIterator
from datetime import UTC, datetime, timedelta

import httpx2
import pytest

from pattacare_mobile import cli
from pattacare_mobile.auth.service import AuthFailedError, AuthService, PatientNotFoundError
from pattacare_mobile.medplum.client import MedplumClient, MedplumUnavailableError
from pattacare_mobile.medplum.factory import build_medplum_client
from tests.conftest import configured_settings
from tests.fake_medplum import FakeMedplum

pytestmark = pytest.mark.anyio

MRN = "ARUNAI-001"
PASSWORD = "sunny morning walk"


class Clock:
    def __init__(self) -> None:
        self.now = datetime(2026, 12, 13, 9, 0, tzinfo=UTC)

    def __call__(self) -> datetime:
        return self.now


@pytest.fixture
async def medplum(fake: FakeMedplum) -> AsyncIterator[MedplumClient]:
    client = build_medplum_client(configured_settings(), fake.transport())
    yield client
    await client.aclose()


@pytest.fixture
def clock() -> Clock:
    return Clock()


@pytest.fixture
def service(medplum: MedplumClient, clock: Clock) -> AuthService:
    return AuthService(configured_settings(), medplum, now=clock)


async def test_a_code_expires_after_72_hours(
    service: AuthService, fake: FakeMedplum, clock: Clock
) -> None:
    fake.add_patient(MRN)
    issued = await service.issue_code(MRN)
    assert issued.expires_at == clock.now + timedelta(hours=72)

    clock.now += timedelta(hours=72)
    with pytest.raises(AuthFailedError):
        await service.activate(MRN, issued.code, PASSWORD)

    (task,) = fake.tasks.values()
    assert task["status"] == "cancelled"
    assert task["statusReason"]["text"] == "Expired"


async def test_a_code_still_works_just_before_it_expires(
    service: AuthService, fake: FakeMedplum, clock: Clock
) -> None:
    fake.add_patient(MRN)
    issued = await service.issue_code(MRN)
    clock.now += timedelta(hours=71, minutes=59)

    tokens = await service.activate(MRN, issued.code, PASSWORD)

    assert tokens.access_token


async def test_the_stored_task_holds_no_readable_code(
    service: AuthService, fake: FakeMedplum
) -> None:
    fake.add_patient(MRN)
    issued = await service.issue_code(MRN)

    (task,) = fake.tasks.values()
    stored = str(task)
    assert issued.code not in stored
    assert issued.code.replace("-", "") not in stored


async def test_two_activations_at_once_cannot_both_use_the_code(
    service: AuthService, fake: FakeMedplum
) -> None:
    fake.add_patient(MRN)
    issued = await service.issue_code(MRN)
    original = fake._update_task

    def someone_else_saves_first(request: httpx2.Request, task_id: str) -> httpx2.Response:
        # Another activation claims the Task between our read and our write.
        fake.tasks[task_id]["meta"]["versionId"] = "99"
        fake._update_task = original  # type: ignore[method-assign]
        return original(request, task_id)

    fake._update_task = someone_else_saves_first  # type: ignore[method-assign]

    with pytest.raises(AuthFailedError):
        await service.activate(MRN, issued.code, PASSWORD)
    assert fake.invites == []


async def test_if_medplum_fails_while_creating_the_login_the_code_still_works(
    service: AuthService, fake: FakeMedplum
) -> None:
    fake.add_patient(MRN)
    issued = await service.issue_code(MRN)
    original = fake._invite

    def failing_invite(request: httpx2.Request) -> httpx2.Response:
        fake._invite = original  # type: ignore[method-assign]
        return httpx2.Response(503)

    fake._invite = failing_invite  # type: ignore[method-assign]

    with pytest.raises(MedplumUnavailableError):
        await service.activate(MRN, issued.code, PASSWORD)
    (task,) = fake.tasks.values()
    assert task["status"] == "requested"

    assert (await service.activate(MRN, issued.code, PASSWORD)).access_token


async def test_two_patients_with_the_same_mrn_are_never_guessed_between(
    service: AuthService, fake: FakeMedplum
) -> None:
    fake.add_patient(MRN)
    fake.add_patient(MRN, given="Other")

    with pytest.raises(PatientNotFoundError):
        await service.issue_code(MRN)


async def test_an_inactive_patient_gets_no_code(service: AuthService, fake: FakeMedplum) -> None:
    patient_id = fake.add_patient(MRN)
    fake.patients[patient_id]["active"] = False

    with pytest.raises(PatientNotFoundError):
        await service.issue_code(MRN)


async def test_the_admin_token_is_reused_between_calls(
    service: AuthService, fake: FakeMedplum
) -> None:
    fake.add_patient(MRN)
    await service.issue_code(MRN)
    await service.issue_code(MRN)

    assert fake.calls.count("POST /oauth2/token") == 1


# ------------------------------------------------------------------ staff command


async def test_staff_command_prints_the_code_once(
    fake: FakeMedplum, capsys: pytest.CaptureFixture[str]
) -> None:
    fake.add_patient(MRN)

    status = await cli.issue_code(MRN, configured_settings(), fake.transport())

    out = capsys.readouterr().out
    assert status == 0
    assert "One-time code:" in out
    assert "Valid until:" in out


async def test_staff_command_reports_an_unknown_mrn(
    fake: FakeMedplum, capsys: pytest.CaptureFixture[str]
) -> None:
    status = await cli.issue_code("NOBODY-9", configured_settings(), fake.transport())

    assert status == 1
    assert "No single active patient" in capsys.readouterr().err


async def test_staff_command_needs_complete_settings(capsys: pytest.CaptureFixture[str]) -> None:
    status = await cli.issue_code(MRN, configured_settings(mrn_system=None))

    assert status == 2
    assert "not complete" in capsys.readouterr().err
