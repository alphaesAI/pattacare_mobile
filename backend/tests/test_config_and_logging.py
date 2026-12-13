import json
import logging

import pytest
from fastapi.testclient import TestClient

from pattacare_mobile.config import Environment, Settings
from pattacare_mobile.log_config import JsonFormatter
from pattacare_mobile.main import create_app


def test_settings_are_read_from_prefixed_environment_variables(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.setenv("PATTACARE_ENVIRONMENT", "production")
    monkeypatch.setenv("PATTACARE_LOG_LEVEL", "WARNING")

    settings = Settings(_env_file=None)  # type: ignore[call-arg]

    assert settings.environment is Environment.PRODUCTION
    assert settings.log_level == "WARNING"


def test_an_unknown_environment_is_refused(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("PATTACARE_ENVIRONMENT", "staging-ish")

    with pytest.raises(ValueError, match="environment"):
        Settings(_env_file=None)  # type: ignore[call-arg]


def test_api_docs_are_hidden_in_production() -> None:
    app = create_app(Settings(environment=Environment.PRODUCTION))
    with TestClient(app) as client:
        assert client.get("/docs").status_code == 404
        assert client.get("/openapi.json").status_code == 404


def test_api_docs_are_available_in_development() -> None:
    app = create_app(Settings(environment=Environment.DEVELOPMENT))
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
