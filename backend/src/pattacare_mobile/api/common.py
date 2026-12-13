"""Pieces shared by the API modules: the bearer token, and turning Medplum problems into
plain messages without internal details."""

from collections.abc import AsyncIterator, Awaitable, Callable
from contextlib import asynccontextmanager
from typing import Annotated

from fastapi import Depends, Header, Request

from ..auth.service import AuthFailedError, AuthService, NotAPatientError
from ..errors import ApiError
from ..medplum.client import InvalidTokenError, MedplumError, MedplumUnavailableError


def get_auth_service(request: Request) -> AuthService:
    service: AuthService | None = getattr(request.app.state, "auth_service", None)
    if service is None:
        raise ApiError(503, "not_configured", "Sign-in is not available right now.")
    return service


def bearer_token(authorization: Annotated[str | None, Header()] = None) -> str:
    scheme, _, token = (authorization or "").partition(" ")
    if scheme.lower() != "bearer" or not token.strip():
        raise ApiError(
            401,
            "not_signed_in",
            "Please sign in.",
            headers={"WWW-Authenticate": "Bearer"},
        )
    return token.strip()


Token = Annotated[str, Depends(bearer_token)]


def session_expired() -> ApiError:
    return ApiError(
        401, "session_expired", "Please sign in again.", headers={"WWW-Authenticate": "Bearer"}
    )


@asynccontextmanager
async def medplum_errors() -> AsyncIterator[None]:
    """Turn Medplum problems into plain messages."""
    try:
        yield
    except MedplumUnavailableError as exc:
        raise ApiError(
            503,
            "service_unavailable",
            "The service is busy. Please try again in a few minutes.",
            headers={"Retry-After": "60"},
        ) from exc
    except MedplumError as exc:
        raise ApiError(502, "service_error", "Something went wrong. Please try again.") from exc


async def guarded[T](call: Callable[[], Awaitable[T]]) -> T:
    """For sign-in calls, which handle wrong details themselves."""
    async with medplum_errors():
        return await call()


async def as_patient[T](call: Callable[[], Awaitable[T]]) -> T:
    """For calls made with a patient's token: an expired session or a non-patient login gets
    a plain answer too."""
    try:
        async with medplum_errors():
            return await call()
    except (AuthFailedError, InvalidTokenError) as exc:
        raise session_expired() from exc
    except NotAPatientError as exc:
        raise ApiError(403, "not_a_patient", "This app is for patients only.") from exc
