"""Reading endpoints for the patient app. Every call uses the patient's own token.

See docs/steps/b5-device-readings.md.
"""

from datetime import datetime
from typing import Annotated, Literal, Self

from fastapi import APIRouter, Depends, Path, Query, Request, Response
from pydantic import AwareDatetime, BaseModel, Field, FiniteFloat

from ..errors import ApiError
from ..readings.model import (
    CLIENT_ID,
    MEASURES,
    OUT_OF_RANGE_MESSAGE,
    NewReading,
    Reading,
    ReadingType,
    Source,
)
from ..readings.service import (
    DeleteNotAllowedError,
    ReadingNotFoundError,
    ReadingService,
    SaveResult,
    SaveStatus,
)
from .common import Token, as_patient

router = APIRouter(prefix="/v1/readings", tags=["readings"])

Number = Annotated[FiniteFloat, Field(ge=0, le=1000)]
ReadingId = Annotated[str, Path(pattern=r"^[A-Za-z0-9\-.]{1,64}$")]


# ------------------------------------------------------------------ bodies in


class _ReadingIn(BaseModel):
    client_id: str = Field(
        pattern=CLIENT_ID.pattern,
        description="Health Connect record ID, or a one-time ID the phone makes for a typed entry",
    )
    measured_at: AwareDatetime
    source: Literal["manual", "health_connect"]
    device: str | None = Field(default=None, pattern=r"^[^\x00-\x1f\x7f]{1,80}$")

    def values(self) -> dict[str, float]:
        raise NotImplementedError

    def to_new(self) -> NewReading:
        return NewReading(
            client_id=self.client_id,
            type=ReadingType(getattr(self, "type")),  # noqa: B009 (set by each subclass)
            values=self.values(),
            measured_at=self.measured_at,
            source=Source(self.source),
            device=self.device.strip() if self.device else None,
        )


class BloodPressureIn(_ReadingIn):
    type: Literal["blood_pressure"]
    systolic: Number
    diastolic: Number
    pulse: Number | None = None

    def values(self) -> dict[str, float]:
        found = {"systolic": self.systolic, "diastolic": self.diastolic}
        return found | ({"pulse": self.pulse} if self.pulse is not None else {})


class OxygenIn(_ReadingIn):
    type: Literal["oxygen"]
    spo2: Number
    pulse: Number | None = None

    def values(self) -> dict[str, float]:
        return {"spo2": self.spo2} | ({"pulse": self.pulse} if self.pulse is not None else {})


class PulseIn(_ReadingIn):
    type: Literal["pulse"]
    bpm: Number

    def values(self) -> dict[str, float]:
        return {"bpm": self.bpm}


class WeightIn(_ReadingIn):
    type: Literal["weight"]
    kg: Number

    def values(self) -> dict[str, float]:
        return {"kg": self.kg}


ReadingIn = Annotated[BloodPressureIn | OxygenIn | PulseIn | WeightIn, Field(discriminator="type")]


class SaveIn(BaseModel):
    readings: list[ReadingIn] = Field(min_length=1, max_length=100)


# ------------------------------------------------------------------ bodies out


class ReadingOut(BaseModel):
    id: str
    type: ReadingType
    values: dict[str, float]
    measured_at: datetime
    source: Source
    device: str | None
    out_of_range: bool
    can_delete: bool
    delete_until: datetime | None
    measured_with: str | None  # for a pulse taken with another reading: that reading's ID

    @classmethod
    def of(cls, reading: Reading, service: ReadingService) -> Self:
        return cls(
            id=reading.id,
            type=reading.type,
            values=reading.values,
            measured_at=reading.measured_at,
            source=reading.source,
            device=reading.device,
            out_of_range=reading.out_of_range,
            can_delete=service.can_delete(reading),
            delete_until=service.delete_until(reading),
            measured_with=reading.measured_with,
        )


class SaveResultOut(BaseModel):
    client_id: str
    status: SaveStatus
    reading: ReadingOut | None
    message: str | None

    @classmethod
    def of(cls, result: SaveResult, service: ReadingService) -> Self:
        return cls(
            client_id=result.client_id,
            status=result.status,
            reading=ReadingOut.of(result.reading, service) if result.reading else None,
            message=result.message,
        )


class SaveOut(BaseModel):
    results: list[SaveResultOut]


class ReadingsOut(BaseModel):
    readings: list[ReadingOut]


class MeasureOut(BaseModel):
    lowest: float  # below this the value is a typing mistake
    highest: float
    usual_low: float | None  # outside this the patient sees the out-of-range message
    usual_high: float | None
    decimals: int


class RulesOut(BaseModel):
    """What the phone needs to check a reading without internet."""

    measures: dict[str, MeasureOut]  # by the names used in readings; bpm also covers "pulse"
    out_of_range_message: str
    manual_max_age_days: int


# ------------------------------------------------------------------ endpoints


def get_reading_service(request: Request) -> ReadingService:
    service: ReadingService | None = getattr(request.app.state, "reading_service", None)
    if service is None:
        raise ApiError(503, "not_configured", "Readings are not available right now.")
    return service


Service = Annotated[ReadingService, Depends(get_reading_service)]


@router.post("")
async def save_readings(body: SaveIn, service: Service, token: Token) -> SaveOut:
    """Save one reading, or up to 100 from a Health Connect sync. Each gets its own result:
    saved, already saved (sent before), or refused with a reason. Sending again is safe."""
    results = await as_patient(lambda: service.save(token, [r.to_new() for r in body.readings]))
    return SaveOut(results=[SaveResultOut.of(r, service) for r in results])


@router.get("")
async def recent_readings(
    service: Service,
    token: Token,
    type: ReadingType | None = None,
    days: Annotated[int, Query(ge=1, le=365)] = 30,
) -> ReadingsOut:
    """The patient's readings, newest first, including ones taken at the hospital."""
    found = await as_patient(lambda: service.recent(token, type, days))
    return ReadingsOut(readings=[ReadingOut.of(r, service) for r in found])


@router.get("/rules")
async def reading_rules(service: Service, token: Token) -> RulesOut:
    """The limits and usual ranges, kept in one place here. The phone saves a copy, so a typing
    mistake or an unusual value is noticed without internet too. The backend still checks."""
    return RulesOut(
        measures={
            name: MeasureOut(
                lowest=m.lowest,
                highest=m.highest,
                usual_low=m.normal_low,
                usual_high=m.normal_high,
                decimals=m.decimals,
            )
            for name, m in MEASURES.items()
        },
        out_of_range_message=OUT_OF_RANGE_MESSAGE,
        manual_max_age_days=service.manual_max_age_days,
    )


@router.delete("/{reading_id}", status_code=204)
async def delete_reading(reading_id: ReadingId, service: Service, token: Token) -> Response:
    """Delete a wrong typed reading within a few minutes of saving it."""
    try:
        await as_patient(lambda: service.delete(token, reading_id))
    except ReadingNotFoundError as exc:
        raise ApiError(404, "reading_not_found", "This reading was not found.") from exc
    except DeleteNotAllowedError as exc:
        raise ApiError(
            409,
            "delete_not_allowed",
            "Only readings you typed in can be deleted, within a few minutes of saving.",
        ) from exc
    return Response(status_code=204)
