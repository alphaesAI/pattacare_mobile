"""Settings, read from environment variables (and a local `.env` file in development)."""

from enum import StrEnum
from functools import lru_cache
from typing import Literal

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

    @property
    def api_docs_enabled(self) -> bool:
        """The interactive API docs are a map for attackers, so production hides them."""
        return self.environment is not Environment.PRODUCTION


@lru_cache
def get_settings() -> Settings:
    return Settings()
