import asyncio

import pytest
from fastapi.testclient import TestClient

from pattacare_mobile import __version__
from pattacare_mobile.api.health import ReadyCheck
from tests.fake_medplum import FakeMedplum


def test_health_reports_ok_and_version(client: TestClient) -> None:
    response = client.get("/health")

    assert response.status_code == 200
    assert response.json() == {"status": "ok", "version": __version__}


def test_unknown_address_returns_404(client: TestClient) -> None:
    assert client.get("/no-such-page").status_code == 404


def test_ready_when_medplum_answers(signin_client: TestClient) -> None:
    response = signin_client.get("/health/ready")

    assert response.status_code == 200
    assert response.json() == {"status": "ok"}


@pytest.mark.parametrize("problem", ["down", "rate_limited"])
def test_not_ready_when_medplum_has_a_problem(
    signin_client: TestClient, fake: FakeMedplum, problem: str
) -> None:
    setattr(fake, problem, True)

    response = signin_client.get("/health/ready")

    assert response.status_code == 503
    assert response.json() == {"status": "unavailable"}
    # This service itself still runs.
    assert signin_client.get("/health").status_code == 200


def test_not_ready_without_medplum_settings(client: TestClient) -> None:
    assert client.get("/health/ready").status_code == 503


def test_medplum_is_asked_at_most_once_in_ten_seconds() -> None:
    now = 100.0
    asked = 0

    async def ask() -> bool:
        nonlocal asked
        asked += 1
        await asyncio.sleep(0)
        return asked == 1

    async def run() -> None:
        nonlocal now
        check = ReadyCheck(ask, lambda: now)
        assert await asyncio.gather(*(check() for _ in range(20))) == [True] * 20
        assert asked == 1
        now = 109.9
        assert await check() is True
        now = 110.0
        assert await check() is False
        assert asked == 2

    asyncio.run(run())
