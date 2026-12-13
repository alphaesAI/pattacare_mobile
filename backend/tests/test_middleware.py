import json

import pytest
from fastapi import APIRouter, FastAPI
from fastapi.testclient import TestClient

from pattacare_mobile.config import Environment, Settings
from pattacare_mobile.main import create_app
from pattacare_mobile.middleware import SECURITY_HEADERS


def test_every_response_has_security_headers(client: TestClient) -> None:
    for path in ("/health", "/no-such-page"):
        response = client.get(path)
        for name, value in SECURITY_HEADERS.items():
            assert response.headers[name] == value


def test_a_new_request_id_is_made_when_none_is_sent(client: TestClient) -> None:
    first = client.get("/health").headers["X-Request-ID"]
    second = client.get("/health").headers["X-Request-ID"]

    assert len(first) == 32
    assert first != second


def test_a_safe_incoming_request_id_is_kept(client: TestClient) -> None:
    response = client.get("/health", headers={"X-Request-ID": "phone-req-12345678"})

    assert response.headers["X-Request-ID"] == "phone-req-12345678"


@pytest.mark.parametrize(
    "bad_id", ["short", "has spaces in it ok", "<script>alert(1)</script>", "x" * 65]
)
def test_an_unsafe_incoming_request_id_is_replaced(client: TestClient, bad_id: str) -> None:
    response = client.get("/health", headers={"X-Request-ID": bad_id})

    assert response.headers["X-Request-ID"] != bad_id


def test_an_unexpected_error_gives_a_plain_500_without_details(app: FastAPI) -> None:
    @app.get("/v1/fails/{patient_id}")
    async def fails(patient_id: str) -> None:
        raise RuntimeError(f"secret detail about {patient_id}")

    with TestClient(app, raise_server_exceptions=False) as client:
        response = client.get("/v1/fails/MRN-0001")

    assert response.status_code == 500
    body = response.json()
    assert body["detail"] == "Internal server error"
    assert body["request_id"] == response.headers["X-Request-ID"]
    assert "secret" not in response.text
    assert response.headers["Cache-Control"] == "no-store"


def _log_lines(output: str) -> list[dict[str, object]]:
    return [json.loads(line) for line in output.splitlines() if line.startswith("{")]


def test_request_log_shows_the_route_template_not_the_real_path(
    capsys: pytest.CaptureFixture[str],
) -> None:
    # Build the app inside the test so its log handler writes to the captured output.
    app = create_app(Settings(_env_file=None, environment=Environment.TEST))  # type: ignore[call-arg]
    # Routes live in routers in the real app, so the test uses one too.
    router = APIRouter(prefix="/v1")

    @router.get("/patients/{patient_id}")
    async def patient(patient_id: str) -> dict[str, str]:
        return {"ok": "yes"}

    app.include_router(router)

    with TestClient(app) as client:
        client.get("/v1/patients/MRN-0001?name=Ravi")
        client.get("/health")
        client.get("/no-such-page")

    output = capsys.readouterr().out
    entries = [e for e in _log_lines(output) if e["message"] == "Request finished"]
    assert [e["route"] for e in entries] == ["/v1/patients/{patient_id}", "/health", "unmatched"]
    assert [e["status_code"] for e in entries] == [200, 200, 404]
    assert all(e["method"] == "GET" and "request_id" in e for e in entries)
    assert "MRN-0001" not in output
    assert "Ravi" not in output
