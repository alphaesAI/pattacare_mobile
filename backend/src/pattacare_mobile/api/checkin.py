"""Daily check-in endpoints for the patient app.

See docs/steps/b6-daily-checkin.md.
"""

from collections.abc import Awaitable, Callable
from datetime import datetime
from typing import Annotated, Any

from fastapi import APIRouter, Depends, Request
from pydantic import BaseModel, Field

from ..checkin.cards import UnusableAnswerError
from ..checkin.service import (
    CheckInService,
    CheckInState,
    MissingAnswersError,
    NoCheckInTodayError,
    QuestionsChangedError,
)
from ..errors import ApiError
from ..mainsystem.client import (
    MainSystemError,
    MainSystemUnavailableError,
    SubmissionConflictError,
)
from .common import Token, as_patient

router = APIRouter(prefix="/v1/checkin", tags=["check-in"])

NOT_SAVED = (
    "Your check-in was not saved. Please try again. "
    "If you feel unwell or this keeps happening, call the hospital."
)


class TodayOut(BaseModel):
    state: CheckInState
    message: str | None
    checkin_id: str | None
    a2ui: dict[str, Any] | None = Field(
        description="One A2UI 1.0 createSurface message with today's cards, when state is ready"
    )
    surgery_day: int | None = Field(
        default=None, description="Days since the operation, when the main system knows it"
    )


class SubmitIn(BaseModel):
    checkin_id: str = Field(pattern=r"^[0-9a-f]{32}$")
    submission_id: str = Field(
        pattern=r"^[A-Za-z0-9-]{16,64}$",
        description="A one-time ID the phone makes for this check-in, so sending again saves once",
    )
    answers: dict[Annotated[str, Field(max_length=64)], Any] = Field(max_length=50)


class ReceivedOut(BaseModel):
    status: str = "received"
    submission_id: str
    saved_at: datetime
    message: str


def get_checkin_service(request: Request) -> CheckInService:
    service: CheckInService | None = getattr(request.app.state, "checkin_service", None)
    if service is None:
        raise ApiError(503, "not_configured", "The check-in is not available right now.")
    return service


Service = Annotated[CheckInService, Depends(get_checkin_service)]


async def _main_system_errors[T](call: Callable[[], Awaitable[T]]) -> T:
    try:
        return await as_patient(call)
    except MainSystemUnavailableError as exc:
        raise ApiError(503, "not_saved", NOT_SAVED, headers={"Retry-After": "60"}) from exc
    except SubmissionConflictError as exc:
        raise ApiError(
            409, "already_used", "This check-in was already sent with other answers."
        ) from exc
    except MainSystemError as exc:
        raise ApiError(502, "service_error", NOT_SAVED) from exc


@router.get("/today")
async def today(service: Service, token: Token) -> TodayOut:
    """Today's check-in as A2UI cards, or why there is none to do."""
    try:
        view = await _main_system_errors(lambda: service.today(token))
    except ApiError as exc:
        if exc.code == "not_saved":
            raise ApiError(
                503,
                "service_unavailable",
                "The service is busy. Please try again in a few minutes.",
                headers={"Retry-After": "60"},
            ) from exc
        raise
    return TodayOut(
        state=view.state,
        message=view.message,
        checkin_id=view.checkin_id,
        a2ui=view.a2ui,
        surgery_day=view.surgery_day,
    )


@router.post("")
async def submit(body: SubmitIn, service: Service, token: Token) -> ReceivedOut:
    """Send today's answers. "Received" only when the main system saved them."""
    try:
        received = await _main_system_errors(
            lambda: service.submit(token, body.checkin_id, body.submission_id, body.answers)
        )
    except UnusableAnswerError as exc:
        raise ApiError(
            422, "invalid_answer", "One of the answers is not valid. Please check it."
        ) from exc
    except MissingAnswersError as exc:
        raise ApiError(
            422,
            "answers_missing",
            "Please answer every question marked as needed.",
        ) from exc
    except QuestionsChangedError as exc:
        raise ApiError(
            409,
            "questions_changed",
            "Today's questions have changed. Please open the check-in again.",
        ) from exc
    except NoCheckInTodayError as exc:
        raise ApiError(409, "no_checkin", "There is no check-in for you today.") from exc
    return ReceivedOut(
        submission_id=received.submission_id,
        saved_at=received.saved_at,
        message=received.message,
    )
