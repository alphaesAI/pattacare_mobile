"""Build the Medplum client from settings."""

import httpx2

from ..config import Settings
from .client import MedplumClient


def build_medplum_client(
    settings: Settings, transport: httpx2.AsyncBaseTransport | None = None
) -> MedplumClient:
    if (
        not settings.medplum_configured
        or settings.medplum_base_url is None
        or settings.medplum_project_id is None
        or settings.medplum_patient_client_id is None
        or settings.medplum_admin_client_id is None
        or settings.medplum_admin_client_secret is None
    ):
        raise ValueError("Medplum settings are incomplete")
    return MedplumClient(
        base_url=settings.medplum_base_url,
        project_id=settings.medplum_project_id,
        patient_client_id=settings.medplum_patient_client_id,
        admin_client_id=settings.medplum_admin_client_id,
        admin_client_secret=settings.medplum_admin_client_secret.get_secret_value(),
        timeout_seconds=settings.medplum_timeout_seconds,
        transport=transport,
    )
