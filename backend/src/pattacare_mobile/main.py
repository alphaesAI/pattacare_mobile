"""Application factory. Run with: uvicorn pattacare_mobile.main:app"""

from fastapi import FastAPI

from . import __version__
from .api import health
from .config import Settings, get_settings
from .log_config import configure_logging
from .middleware import request_context


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or get_settings()
    configure_logging(settings.log_level)

    docs = settings.api_docs_enabled
    app = FastAPI(
        title="Pattacare Mobile API",
        version=__version__,
        docs_url="/docs" if docs else None,
        redoc_url=None,
        openapi_url="/openapi.json" if docs else None,
    )
    app.middleware("http")(request_context)
    app.include_router(health.router)
    return app


app = create_app()
