import json
import logging
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from pattacare_mobile.config import Environment, Settings, load_settings
from pattacare_mobile.log_config import JsonFormatter
from pattacare_mobile.main import create_app
from tests.conftest import configured_settings


def test_settings_are_read_from_prefixed_environment_variables(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.setenv("PATTACARE_ENVIRONMENT", "development")
    monkeypatch.setenv("PATTACARE_LOG_LEVEL", "WARNING")
    monkeypatch.setenv("PATTACARE_LOGIN_LOCK_MINUTES", "30")

    settings = Settings(_env_file=None)  # type: ignore[call-arg]

    assert settings.environment is Environment.DEVELOPMENT
    assert settings.log_level == "WARNING"
    assert settings.login_lock_minutes == 30


def test_production_refuses_to_start_without_medplum_settings() -> None:
    with pytest.raises(ValueError, match="required in production"):
        Settings(_env_file=None, environment=Environment.PRODUCTION)  # type: ignore[call-arg]


def test_production_needs_https_for_medplum() -> None:
    with pytest.raises(ValueError, match="https"):
        configured_settings(
            environment=Environment.PRODUCTION, medplum_base_url="http://medplum.example/"
        )


def test_http_is_allowed_only_for_a_local_medplum_in_development() -> None:
    local = configured_settings(medplum_base_url="http://localhost:8103/")
    assert local.medplum_base_url == "http://localhost:8103/"
    with pytest.raises(ValueError, match="https"):
        configured_settings(medplum_base_url="http://medplum.example/")


@pytest.mark.parametrize(
    "address",
    [
        "http://localhost.example.com/",
        "http://127.0.0.1.example.com/",
        "http://localhost@example.com/",
        "ftp://localhost/",
        "https:///fhir",
        "medplum",
    ],
)
def test_addresses_that_only_look_local_are_refused(address: str) -> None:
    with pytest.raises(ValueError, match="https"):
        configured_settings(medplum_base_url=address)
    with pytest.raises(ValueError, match="https"):
        configured_settings(main_api_base_url=address)


def test_http_is_allowed_for_the_one_named_medplum_on_the_same_server() -> None:
    inside = {"environment": Environment.PRODUCTION, "medplum_internal_host": "medplum"}
    assert configured_settings(medplum_base_url="http://medplum:8103/", **inside)
    for address in ("http://other:8103/", "http://medplum.example.com/", "http://localhost:8103/"):
        with pytest.raises(ValueError, match="https"):
            configured_settings(medplum_base_url=address, **inside)
    # Only for Medplum, not for the main system.
    with pytest.raises(ValueError, match="https"):
        configured_settings(main_api_base_url="http://medplum:8103/", **inside)


@pytest.mark.parametrize("name", ["medplum.example.com", "10.0.0.1", "", "med plum"])
def test_the_inside_name_cannot_be_an_internet_address(name: str) -> None:
    with pytest.raises(ValueError, match="medplum_internal_host"):
        configured_settings(medplum_internal_host=name)


def test_secrets_are_read_from_files(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.chdir(tmp_path)  # away from a local .env
    folder = tmp_path / "secrets"
    folder.mkdir()
    (folder / "pattacare_medplum_admin_client_secret").write_text("from-the-file\n")

    secret = load_settings(folder).medplum_admin_client_secret

    assert secret is not None
    assert secret.get_secret_value() == "from-the-file"
    assert "from-the-file" not in repr(load_settings(folder))
    assert load_settings(tmp_path / "missing").medplum_admin_client_secret is None


def test_a_settings_error_does_not_print_secrets() -> None:
    with pytest.raises(ValueError, match="at least 32") as error:
        Settings(_env_file=None, activation_code_key="short-and-secret")  # type: ignore[call-arg]

    assert "short-and-secret" not in str(error.value)


def test_a_short_activation_code_key_is_refused() -> None:
    with pytest.raises(ValueError, match="at least 32"):
        configured_settings(activation_code_key="too-short")


def test_an_unknown_environment_is_refused(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("PATTACARE_ENVIRONMENT", "staging-ish")

    with pytest.raises(ValueError, match="environment"):
        Settings(_env_file=None)  # type: ignore[call-arg]


def test_api_docs_are_hidden_in_production() -> None:
    app = create_app(configured_settings(environment=Environment.PRODUCTION))
    with TestClient(app) as client:
        assert client.get("/docs").status_code == 404
        assert client.get("/openapi.json").status_code == 404


def test_api_docs_are_available_in_development() -> None:
    app = create_app(Settings(_env_file=None, environment=Environment.DEVELOPMENT))  # type: ignore[call-arg]
    with TestClient(app) as client:
        assert client.get("/docs").status_code == 200


def test_log_lines_drop_extra_fields_that_are_not_allowed() -> None:
    record = logging.LogRecord("t", logging.INFO, __file__, 1, "hello", None, None)
    record.__dict__.update({"route": "/health", "patient_name": "Ravi", "mrn": "MRN-0001"})

    entry = json.loads(JsonFormatter().format(record))

    assert entry["message"] == "hello"
    assert entry["route"] == "/health"
    assert "patient_name" not in entry
    assert "mrn" not in entry
