from fastapi.testclient import TestClient

from pattacare_mobile import __version__


def test_health_reports_ok_and_version(client: TestClient) -> None:
    response = client.get("/health")

    assert response.status_code == 200
    assert response.json() == {"status": "ok", "version": __version__}


def test_unknown_address_returns_404(client: TestClient) -> None:
    assert client.get("/no-such-page").status_code == 404
