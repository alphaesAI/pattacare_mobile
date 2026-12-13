"""Settings, read from environment variables (and a local `.env` file in development)."""

from enum import StrEnum
from functools import lru_cache
from typing import Literal, Self

from pydantic import Field, SecretStr, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class Environment(StrEnum):
    DEVELOPMENT = "development"
    TEST = "test"
    PRODUCTION = "production"


class Settings(BaseSettings):
    """All settings use the `PATTACARE_` prefix, e.g. `PATTACARE_ENVIRONMENT=production`."""

    model_config = SettingsConfigDict(
        env_prefix="PATTACARE_",
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
        frozen=True,
    )

    environment: Environment = Environment.DEVELOPMENT
    log_level: Literal["DEBUG", "INFO", "WARNING", "ERROR"] = "INFO"

    # ---- Medplum ----
    # All Medplum settings must be set for sign-in to work; see `medplum_configured`.
    medplum_base_url: str | None = None
    medplum_project_id: str | None = None
    # Public ClientApplication that patients sign in through (authorization code + PKCE).
    medplum_patient_client_id: str | None = None
    # The backend's own ClientApplication (client credentials). Used only to look up patients,
    # manage activation codes and create patient logins. Never sent to the app.
    medplum_admin_client_id: str | None = None
    medplum_admin_client_secret: SecretStr | None = None
    # AccessPolicy that limits a patient to their own records (uses %patient).
    medplum_patient_access_policy_id: str | None = None
    medplum_timeout_seconds: float = Field(default=10.0, gt=0, le=60)

    # ---- Patients and sign-in ----
    # FHIR identifier system of the hospital number (MRN) on Patient resources.
    mrn_system: str | None = None
    # Domain of the hidden login email made from the MRN. No email is ever sent to it.
    patient_email_domain: str = "patients.pattacare.com"
    # Secret key used to hash one-time activation codes before they are stored.
    activation_code_key: SecretStr | None = None
    activation_code_ttl_hours: int = Field(default=72, ge=1, le=24 * 14)
    activation_code_max_attempts: int = Field(default=5, ge=1, le=20)
    login_max_failures: int = Field(default=5, ge=1, le=20)
    login_lock_minutes: int = Field(default=15, ge=1, le=24 * 60)
    # Requests to sign-in addresses allowed per client IP per minute.
    auth_requests_per_ip_per_minute: int = Field(default=10, ge=1, le=1000)

    @property
    def api_docs_enabled(self) -> bool:
        """The interactive API docs are a map for attackers, so production hides them."""
        return self.environment is not Environment.PRODUCTION

    @property
    def medplum_configured(self) -> bool:
        return all(
            (
                self.medplum_base_url,
                self.medplum_project_id,
                self.medplum_patient_client_id,
                self.medplum_admin_client_id,
                self.medplum_admin_client_secret,
                self.medplum_patient_access_policy_id,
                self.mrn_system,
                self.activation_code_key,
            )
        )

    @model_validator(mode="after")
    def _check(self) -> Self:
        if self.medplum_base_url and not self.medplum_base_url.startswith("https://"):
            local = self.medplum_base_url.startswith(("http://localhost", "http://127.0.0.1"))
            if self.environment is Environment.PRODUCTION or not local:
                raise ValueError("medplum_base_url must use https (http only for localhost)")
        key = self.activation_code_key
        if key is not None and len(key.get_secret_value()) < 32:
            raise ValueError("activation_code_key must be at least 32 characters")
        if self.environment is Environment.PRODUCTION and not self.medplum_configured:
            raise ValueError("all Medplum and sign-in settings are required in production")
        return self


@lru_cache
def get_settings() -> Settings:
    return Settings()
