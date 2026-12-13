from collections.abc import Iterator
from typing import Any

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from pattacare_mobile.config import Environment, Settings
from pattacare_mobile.main import create_app
from tests.fake_medplum import (
    ADMIN_CLIENT_ID,
    ADMIN_CLIENT_SECRET,
    MRN_SYSTEM,
    PATIENT_CLIENT_ID,
    PROJECT_ID,
    FakeMedplum,
)

TEST_CODE_KEY = "test-activation-code-key-0123456789abcdef"


def configured_settings(**overrides: Any) -> Settings:
    """Complete settings pointing at the stand-in Medplum."""
    values: dict[str, Any] = {
        "environment": Environment.TEST,
        "medplum_base_url": "https://medplum.test/",
        "medplum_project_id": PROJECT_ID,
        "medplum_patient_client_id": PATIENT_CLIENT_ID,
        "medplum_admin_client_id": ADMIN_CLIENT_ID,
        "medplum_admin_client_secret": ADMIN_CLIENT_SECRET,
        "medplum_patient_access_policy_id": "patient-policy",
        "mrn_system": MRN_SYSTEM,
        "activation_code_key": TEST_CODE_KEY,
        "auth_requests_per_ip_per_minute": 1000,
    }
    values.update(overrides)
    return Settings(_env_file=None, **values)  # type: ignore[call-arg]


@pytest.fixture
def anyio_backend() -> str:
    return "asyncio"


@pytest.fixture
def app() -> FastAPI:
    """The app with no Medplum settings."""
    return create_app(Settings(_env_file=None, environment=Environment.TEST))  # type: ignore[call-arg]


@pytest.fixture
def client(app: FastAPI) -> Iterator[TestClient]:
    with TestClient(app, raise_server_exceptions=False) as test_client:
        yield test_client


@pytest.fixture
def fake() -> FakeMedplum:
    return FakeMedplum()


@pytest.fixture
def signin_client(fake: FakeMedplum) -> Iterator[TestClient]:
    """The app wired to the stand-in Medplum."""
    app = create_app(configured_settings(), medplum_transport=fake.transport())
    with TestClient(app, raise_server_exceptions=False) as test_client:
        yield test_client
