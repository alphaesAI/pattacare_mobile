"""Settings, read from environment variables (and a local `.env` file in development).

On a server the secrets come from files instead: one file per setting in `/run/secrets`, named
like the variable in small letters, e.g. `/run/secrets/pattacare_medplum_admin_client_secret`.
"""

from enum import StrEnum
from functools import lru_cache
from pathlib import Path
from typing import Literal, Self
from urllib.parse import urlsplit
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from pydantic import Field, SecretStr, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

SECRETS_DIR = Path("/run/secrets")
LOCAL_HOSTS = ("localhost", "127.0.0.1")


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
        # A settings error must not print the values: secrets would end up in the server's log.
        hide_input_in_errors=True,
    )

    environment: Environment = Environment.DEVELOPMENT
    log_level: Literal["DEBUG", "INFO", "WARNING", "ERROR"] = "INFO"

    # ---- Medplum ----
    # All Medplum settings must be set for sign-in to work; see `medplum_configured`.
    medplum_base_url: str | None = None
    # Only when Medplum runs on the same server: its name inside Docker, e.g. `medplum`. http is
    # then allowed for exactly this name, because the calls never leave the server.
    medplum_internal_host: str | None = Field(default=None, pattern=r"^[a-z0-9][a-z0-9-]*$")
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

    # ---- Medicines ----
    # Time zone of the hospital. Dose times in prescriptions are read in this zone.
    hospital_timezone: str = "Asia/Kolkata"
    # A dose with no answer this long after its time counts as missed.
    dose_missed_after_minutes: int = Field(default=60, ge=5, le=24 * 60)
    # How early before its time a dose may be recorded.
    dose_early_minutes: int = Field(default=120, ge=0, le=24 * 60)
    # How old an answer may be when it arrives: it was given without internet and sent later.
    dose_answer_max_age_days: int = Field(default=3, ge=0, le=30)
    # How long after recording an answer the patient may undo it.
    dose_undo_minutes: int = Field(default=10, ge=0, le=24 * 60)

    # ---- Main PattaCare system (check-in questions and scoring) ----
    # Its server-to-server check-in API. Without these, the check-in answers 503.
    main_api_base_url: str | None = None
    main_api_key: SecretStr | None = None
    main_api_timeout_seconds: float = Field(default=10.0, gt=0, le=60)

    # ---- Readings ----
    # How old a reading may be when it arrives: typed in, or synced from Health Connect.
    reading_manual_max_age_days: int = Field(default=7, ge=1, le=365)
    reading_sync_max_age_days: int = Field(default=30, ge=1, le=365)
    # How long after saving a typed reading the patient may delete it.
    reading_delete_minutes: int = Field(default=10, ge=0, le=24 * 60)

    @property
    def api_docs_enabled(self) -> bool:
        """The interactive API docs are a map for attackers, so production hides them."""
        return self.environment is not Environment.PRODUCTION

    @property
    def timezone(self) -> ZoneInfo:
        return ZoneInfo(self.hospital_timezone)

    @property
    def checkin_configured(self) -> bool:
        return bool(self.main_api_base_url and self.main_api_key)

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

    def _is_safe(self, address: str, internal_host: str | None = None) -> bool:
        """Patient data and secrets only travel encrypted, or inside one computer."""
        parts = urlsplit(address)
        if not parts.hostname:
            return False
        if parts.scheme == "https":
            return True
        if parts.scheme != "http":
            return False
        if internal_host and parts.hostname == internal_host:
            return True
        return self.environment is not Environment.PRODUCTION and parts.hostname in LOCAL_HOSTS

    @model_validator(mode="after")
    def _check(self) -> Self:
        if self.medplum_base_url and not self._is_safe(
            self.medplum_base_url, self.medplum_internal_host
        ):
            raise ValueError(
                "medplum_base_url must use https (http only for localhost in development, or for "
                "medplum_internal_host)"
            )
        try:
            ZoneInfo(self.hospital_timezone)
        except (ZoneInfoNotFoundError, ValueError) as exc:
            raise ValueError("hospital_timezone must be an IANA time zone") from exc
        if self.main_api_base_url and not self._is_safe(self.main_api_base_url):
            raise ValueError(
                "main_api_base_url must use https (http only for localhost in development)"
            )
        main_key = self.main_api_key
        if main_key is not None and len(main_key.get_secret_value()) < 32:
            raise ValueError("main_api_key must be at least 32 characters")
        key = self.activation_code_key
        if key is not None and len(key.get_secret_value()) < 32:
            raise ValueError("activation_code_key must be at least 32 characters")
        if self.environment is Environment.PRODUCTION and not self.medplum_configured:
            raise ValueError("all Medplum and sign-in settings are required in production")
        return self


@lru_cache
def get_settings() -> Settings:
    return load_settings()


def load_settings(secrets_dir: Path = SECRETS_DIR) -> Settings:
    # An environment variable wins over a file with the same name.
    return Settings(_secrets_dir=secrets_dir if secrets_dir.is_dir() else None)
