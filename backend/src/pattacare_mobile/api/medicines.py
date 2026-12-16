"""Medicine endpoints for the patient app. Every call uses the patient's own token.

See docs/steps/b4-medicines.md.
"""

from datetime import date, datetime
from typing import Annotated, Self

from fastapi import APIRouter, Depends, Path, Request
from pydantic import AwareDatetime, BaseModel, Field, model_validator

from ..errors import ApiError
from ..medicines.schedule import DOSE_ID, Medicine
from ..medicines.service import (
    AlreadyAnsweredError,
    Answer,
    AnswerTooOldError,
    DoseNotFoundError,
    DoseStatus,
    DoseView,
    MedicineService,
    SkipReason,
    TooEarlyError,
    UndoNotAllowedError,
)
from ..medplum.client import VersionConflictError
from .common import Token, as_patient

router = APIRouter(prefix="/v1/medicines", tags=["medicines"])

DoseId = Annotated[str, Path(pattern=DOSE_ID.pattern, max_length=80)]


# ------------------------------------------------------------------ bodies


class MedicineOut(BaseModel):
    id: str
    name: str
    dose: str | None
    instructions: str | None
    as_needed: bool
    times: list[str] = Field(description="Dose times each day, HH:MM in the hospital's zone")
    reminders: bool
    starts: datetime | None
    ends: datetime | None

    @classmethod
    def of(cls, medicine: Medicine) -> Self:
        return cls(
            id=medicine.id,
            name=medicine.name,
            dose=medicine.dose,
            instructions=medicine.instructions,
            as_needed=medicine.as_needed,
            times=[t.strftime("%H:%M") for t in medicine.times],
            reminders=bool(medicine.times),
            starts=medicine.starts,
            ends=medicine.ends,
        )


class MedicinesOut(BaseModel):
    timezone: str
    medicines: list[MedicineOut]


class DoseOut(BaseModel):
    dose_id: str
    medicine_id: str
    name: str
    dose: str | None
    time: datetime
    status: DoseStatus
    answered_at: datetime | None
    skip_reason: SkipReason | None
    can_answer: bool
    can_undo: bool

    @classmethod
    def of(cls, view: DoseView) -> Self:
        return cls(
            dose_id=view.dose_id,
            medicine_id=view.medicine_id,
            name=view.name,
            dose=view.dose,
            time=view.at,
            status=view.status,
            answered_at=view.answered_at,
            skip_reason=view.skip_reason,
            can_answer=view.can_answer,
            can_undo=view.can_undo,
        )


class TodayOut(BaseModel):
    date: date
    timezone: str
    doses: list[DoseOut]


class AnswerIn(BaseModel):
    dose_id: str = Field(pattern=DOSE_ID.pattern, max_length=80)
    answer: Answer
    skip_reason: SkipReason | None = None
    answered_at: AwareDatetime | None = Field(
        default=None,
        description="When the patient answered, for answers sent later. Without it: now.",
    )

    @model_validator(mode="after")
    def _reason_only_when_skipped(self) -> Self:
        if self.skip_reason is not None and self.answer is not Answer.SKIPPED:
            raise ValueError("skip_reason is only for skipped doses")
        return self


# ------------------------------------------------------------------ dependencies


def get_medicine_service(request: Request) -> MedicineService:
    service: MedicineService | None = getattr(request.app.state, "medicine_service", None)
    if service is None:
        raise ApiError(503, "not_configured", "Medicines are not available right now.")
    return service


Service = Annotated[MedicineService, Depends(get_medicine_service)]

NOT_FOUND = ApiError(404, "dose_not_found", "This dose is not in today's schedule.")


def _timezone(request: Request) -> str:
    return str(request.app.state.settings.hospital_timezone)


# ------------------------------------------------------------------ endpoints


@router.get("")
async def medicines(request: Request, service: Service, token: Token) -> MedicinesOut:
    """The patient's active prescriptions and their daily dose times."""
    found = await as_patient(lambda: service.medicines(token))
    return MedicinesOut(timezone=_timezone(request), medicines=[MedicineOut.of(m) for m in found])


@router.get("/today")
async def today(request: Request, service: Service, token: Token) -> TodayOut:
    """Today's doses in time order, each with its status."""
    view = await as_patient(lambda: service.today(token))
    return TodayOut(
        date=view.day, timezone=_timezone(request), doses=[DoseOut.of(d) for d in view.doses]
    )


@router.post("/doses")
async def answer_dose(body: AnswerIn, service: Service, token: Token) -> DoseOut:
    """Record a dose as taken or skipped, on the dose's own day. An answer given without internet
    may arrive some days later. Sending the same answer again is safe."""
    try:
        view = await as_patient(
            lambda: service.answer(
                token, body.dose_id, body.answer, body.skip_reason, body.answered_at
            )
        )
    except DoseNotFoundError as exc:
        raise NOT_FOUND from exc
    except TooEarlyError as exc:
        raise ApiError(
            422,
            "too_early",
            f"This dose can be recorded from {exc.opens_at:%H:%M}.",
        ) from exc
    except AnswerTooOldError as exc:
        raise ApiError(
            422, "answer_too_old", "This answer is too old to be recorded. Tell your care team."
        ) from exc
    except AlreadyAnsweredError as exc:
        raise ApiError(
            409, "already_answered", "This dose is already recorded. Undo it first to change it."
        ) from exc
    return DoseOut.of(view)


@router.delete("/doses/{dose_id}/answer")
async def undo_dose(dose_id: DoseId, service: Service, token: Token) -> DoseOut:
    """Undo an answer within a few minutes of recording it, for a wrong tap."""
    try:
        view = await as_patient(lambda: service.undo(token, dose_id))
    except DoseNotFoundError as exc:
        raise NOT_FOUND from exc
    except UndoNotAllowedError as exc:
        raise ApiError(409, "undo_not_allowed", "This answer can no longer be changed.") from exc
    except VersionConflictError as exc:
        raise ApiError(409, "changed", "This dose just changed. Please refresh.") from exc
    return DoseOut.of(view)
