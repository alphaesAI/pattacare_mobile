"""Sign-in endpoints for the patient app.

See docs/decisions/0004-patient-sign-in-with-medplum-accounts.md.
"""

from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Request, Response
from pydantic import BaseModel, Field

from ..auth.limiter import RateLimit
from ..auth.service import (
    AccountLockedError,
    AuthFailedError,
    AuthService,
    PasswordNotAllowedError,
)
from ..errors import ApiError
from ..medplum.client import Tokens
from .common import Token, as_patient, get_auth_service, guarded

router = APIRouter(prefix="/v1", tags=["sign-in"])

WRONG_DETAILS = "The hospital number, code or password is not correct."
WRONG_PASSWORD = "The hospital number or password is not correct."  # noqa: S105 (a message)


# ------------------------------------------------------------------ request and response bodies


class ActivateRequest(BaseModel):
    mrn: str = Field(min_length=1, max_length=64)
    code: str = Field(min_length=1, max_length=32)
    password: str = Field(min_length=1, max_length=256)


class LoginRequest(BaseModel):
    mrn: str = Field(min_length=1, max_length=64)
    password: str = Field(min_length=1, max_length=256)


class RefreshRequest(BaseModel):
    refresh_token: str = Field(min_length=1, max_length=4096)


class TokenResponse(BaseModel):
    access_token: str
    refresh_token: str
    token_type: Literal["Bearer"] = "Bearer"  # noqa: S105 (the OAuth token type)
    expires_in: int

    @classmethod
    def of(cls, tokens: Tokens) -> "TokenResponse":
        return cls(
            access_token=tokens.access_token,
            refresh_token=tokens.refresh_token,
            expires_in=tokens.expires_in,
        )


class MeResponse(BaseModel):
    patient_id: str
    name: str
    mrn: str | None


# ------------------------------------------------------------------ dependencies


def _ip_limit(request: Request) -> None:
    limit: RateLimit = request.app.state.auth_rate_limit
    client = request.client.host if request.client else "unknown"
    if not limit.allow(client):
        raise ApiError(
            429,
            "too_many_requests",
            "Too many attempts. Please wait a minute and try again.",
            headers={"Retry-After": "60"},
        )


Service = Annotated[AuthService, Depends(get_auth_service)]


# ------------------------------------------------------------------ endpoints


@router.post("/auth/activate", dependencies=[Depends(_ip_limit)])
async def activate(body: ActivateRequest, service: Service) -> TokenResponse:
    """Hospital number + one-time code + new password. Returns tokens.

    Used for the first setup, and again with a new code when a patient forgot their password.
    """
    try:
        tokens = await guarded(lambda: service.activate(body.mrn, body.code, body.password))
    except PasswordNotAllowedError as exc:
        raise ApiError(422, "password_not_allowed", str(exc)) from exc
    except AuthFailedError as exc:
        raise ApiError(401, "wrong_details", WRONG_DETAILS) from exc
    return TokenResponse.of(tokens)


@router.post("/auth/login", dependencies=[Depends(_ip_limit)])
async def login(body: LoginRequest, service: Service) -> TokenResponse:
    """Hospital number + password. Locks for a while after too many wrong passwords."""
    try:
        tokens = await guarded(lambda: service.login(body.mrn, body.password))
    except AccountLockedError as exc:
        minutes = max(1, (exc.seconds + 59) // 60)
        raise ApiError(
            429,
            "account_locked",
            f"Too many wrong passwords. Please try again in {minutes} minutes.",
            headers={"Retry-After": str(exc.seconds)},
        ) from exc
    except AuthFailedError as exc:
        raise ApiError(401, "wrong_details", WRONG_PASSWORD) from exc
    return TokenResponse.of(tokens)


@router.post("/auth/refresh", dependencies=[Depends(_ip_limit)])
async def refresh(body: RefreshRequest, service: Service) -> TokenResponse:
    """Swap a refresh token for new tokens, so the patient stays signed in."""
    try:
        tokens = await guarded(lambda: service.refresh(body.refresh_token))
    except AuthFailedError as exc:
        raise ApiError(401, "session_expired", "Please sign in again.") from exc
    return TokenResponse.of(tokens)


@router.post("/auth/logout", status_code=204)
async def logout(service: Service, token: Token) -> Response:
    """End the session in Medplum, so its tokens stop working."""
    await guarded(lambda: service.logout(token))
    return Response(status_code=204)


@router.get("/me")
async def me(service: Service, token: Token) -> MeResponse:
    """Who is signed in. Read with the patient's own token."""
    patient = await as_patient(lambda: service.me(token))
    return MeResponse(patient_id=patient.patient_id, name=patient.name, mrn=patient.mrn)
