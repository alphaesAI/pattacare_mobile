"""Application factory. Run with: uvicorn pattacare_mobile.main:app"""

import logging
from collections.abc import AsyncIterator, Callable
from contextlib import asynccontextmanager
from datetime import UTC, datetime

import httpx2
from fastapi import FastAPI

from . import __version__
from .api import auth, health, medicines, readings
from .auth.limiter import RateLimit
from .auth.service import AuthService
from .config import Settings, get_settings
from .errors import register_error_handlers
from .log_config import configure_logging
from .medicines.service import MedicineService
from .medplum.client import MedplumClient
from .medplum.factory import build_medplum_client
from .middleware import request_context
from .readings.service import ReadingService

logger = logging.getLogger("pattacare_mobile")


def create_app(
    settings: Settings | None = None,
    *,
    medplum_transport: httpx2.AsyncBaseTransport | None = None,
    now: Callable[[], datetime] = lambda: datetime.now(UTC),
) -> FastAPI:
    """Build the app. Tests pass `medplum_transport` to answer Medplum calls with a stand-in,
    and `now` to control the clock."""
    settings = settings or get_settings()
    configure_logging(settings.log_level)

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        medplum: MedplumClient | None = None
        if settings.medplum_configured:
            medplum = build_medplum_client(settings, medplum_transport)
            app.state.auth_service = AuthService(settings, medplum)
            app.state.medicine_service = MedicineService(
                settings, medplum, app.state.auth_service, now
            )
            app.state.reading_service = ReadingService(
                settings, medplum, app.state.auth_service, now
            )
        else:
            app.state.auth_service = None
            app.state.medicine_service = None
            app.state.reading_service = None
            logger.warning("Medplum is not configured; sign-in, medicines and readings answer 503")
        try:
            yield
        finally:
            if medplum is not None:
                await medplum.aclose()

    docs = settings.api_docs_enabled
    app = FastAPI(
        title="Pattacare Mobile API",
        version=__version__,
        docs_url="/docs" if docs else None,
        redoc_url=None,
        openapi_url="/openapi.json" if docs else None,
        lifespan=lifespan,
    )
    app.state.settings = settings
    app.state.auth_rate_limit = RateLimit(settings.auth_requests_per_ip_per_minute, 60)
    app.middleware("http")(request_context)
    register_error_handlers(app)
    app.include_router(health.router)
    app.include_router(auth.router)
    app.include_router(medicines.router)
    app.include_router(readings.router)
    return app


app = create_app()
