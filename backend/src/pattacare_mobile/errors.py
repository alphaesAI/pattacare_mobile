"""One error shape for every API error: {"error": {"code": ..., "message": ...}}.

Messages are written for the patient and never contain internal details.
"""

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse


class ApiError(Exception):
    def __init__(
        self,
        status_code: int,
        code: str,
        message: str,
        headers: dict[str, str] | None = None,
    ) -> None:
        super().__init__(message)
        self.status_code = status_code
        self.code = code
        self.message = message
        self.headers = headers or {}


def _body(code: str, message: str) -> dict[str, dict[str, str]]:
    return {"error": {"code": code, "message": message}}


async def _api_error(request: Request, exc: Exception) -> JSONResponse:
    if not isinstance(exc, ApiError):  # pragma: no cover - registered for ApiError only
        raise exc
    return JSONResponse(
        status_code=exc.status_code, content=_body(exc.code, exc.message), headers=exc.headers
    )


async def _validation_error(request: Request, exc: Exception) -> JSONResponse:
    # FastAPI's default echoes the submitted values back, which could include a password.
    return JSONResponse(
        status_code=422,
        content=_body("invalid_request", "Some fields are missing or not in the right format."),
    )


def register_error_handlers(app: FastAPI) -> None:
    app.add_exception_handler(ApiError, _api_error)
    app.add_exception_handler(RequestValidationError, _validation_error)
