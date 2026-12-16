"""Medplum sees the address of each phone, as the proxy in front reports it."""

from collections.abc import Iterator

import httpx2
import pytest
from fastapi.testclient import TestClient
from uvicorn.middleware.proxy_headers import ProxyHeadersMiddleware

from pattacare_mobile.client_address import valid_address
from pattacare_mobile.main import create_app
from tests.conftest import configured_settings
from tests.fake_medplum import FakeMedplum

PROXY = "172.30.0.1"


class Seen:
    """Remembers which address Medplum was told, per call."""

    def __init__(self, fake: FakeMedplum) -> None:
        self.calls: list[tuple[str, str | None]] = []
        self._fake = fake

    def handle(self, request: httpx2.Request) -> httpx2.Response:
        self.calls.append((request.url.path, request.headers.get("x-forwarded-for")))
        return self._fake.handle(request)

    def of(self, path: str) -> list[str | None]:
        return [address for called, address in self.calls if called == path]


@pytest.fixture
def seen(fake: FakeMedplum) -> Seen:
    return Seen(fake)


def phone(seen: Seen, connects_from: str) -> Iterator[TestClient]:
    app = create_app(configured_settings(), medplum_transport=httpx2.MockTransport(seen.handle))
    # What uvicorn puts around the app, trusting only the proxy.
    behind_proxy = ProxyHeadersMiddleware(app, trusted_hosts=PROXY)  # type: ignore[arg-type]
    with TestClient(app):  # starts the app
        yield TestClient(behind_proxy, client=(connects_from, 50000))


@pytest.fixture
def through_proxy(seen: Seen) -> Iterator[TestClient]:
    yield from phone(seen, PROXY)


@pytest.fixture
def around_proxy(seen: Seen) -> Iterator[TestClient]:
    yield from phone(seen, "198.51.100.9")


def sign_in(client: TestClient, fake: FakeMedplum, forwarded: str | None) -> None:
    patient = fake.add_patient("ARUNAI-001")
    fake.users[f"patient-{patient}@patients.pattacare.com"] = {
        "password": "a good password",
        "profile": f"Patient/{patient}",
    }
    response = client.post(
        "/v1/auth/login",
        json={"mrn": "ARUNAI-001", "password": "a good password"},
        headers={"X-Forwarded-For": forwarded} if forwarded else {},
    )
    assert response.status_code == 200


def test_medplum_gets_the_address_of_the_phone(
    through_proxy: TestClient, seen: Seen, fake: FakeMedplum
) -> None:
    sign_in(through_proxy, fake, "203.0.113.7")

    assert seen.of("/auth/login") == ["203.0.113.7"]
    # The backend's own token first, then the patient's.
    assert seen.of("/oauth2/token") == [None, "203.0.113.7"]
    # The backend looks up the patient as itself.
    assert seen.of("/fhir/R4/Patient") == [None]


def test_a_phone_that_does_not_come_through_the_proxy_cannot_choose_its_address(
    around_proxy: TestClient, seen: Seen, fake: FakeMedplum
) -> None:
    sign_in(around_proxy, fake, "203.0.113.7")

    assert seen.of("/auth/login") == ["198.51.100.9"]


def test_a_value_that_is_no_address_is_not_passed_on(
    through_proxy: TestClient, seen: Seen, fake: FakeMedplum
) -> None:
    sign_in(through_proxy, fake, "not-an-address")

    assert seen.of("/auth/login") == [None]


@pytest.mark.parametrize(
    ("host", "expected"),
    [
        ("203.0.113.7", "203.0.113.7"),
        ("2001:DB8::1", "2001:db8::1"),
        ("203.0.113.7, 10.0.0.1", None),
        ("testclient", None),
        ("", None),
        (None, None),
    ],
)
def test_only_real_addresses_count(host: str | None, expected: str | None) -> None:
    assert valid_address(host) == expected


def test_a_proxy_that_is_not_trusted_is_reported_once(
    through_proxy: TestClient, around_proxy: TestClient, caplog: pytest.LogCaptureFixture
) -> None:
    def warnings() -> int:
        return sum("FORWARDED_ALLOW_IPS" in r.getMessage() for r in caplog.records)

    through_proxy.get("/health", headers={"X-Forwarded-For": "203.0.113.7"})
    around_proxy.get("/health")
    assert warnings() == 0

    for _ in range(2):
        around_proxy.get("/health", headers={"X-Forwarded-For": "203.0.113.7"})
    assert warnings() == 1
    assert "203.0.113.7" not in caplog.text
