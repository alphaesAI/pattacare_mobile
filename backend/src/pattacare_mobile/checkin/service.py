"""The daily check-in for the signed-in patient.

The main PattaCare system gives the questions and scores the answers (docs/decisions/0007). This
service turns the questions into A2UI cards, checks the answers against those cards, and hands
them over as a FHIR QuestionnaireResponse. The patient is told "received" only when the main
system confirms the check-in was saved.
"""

import logging
from collections.abc import Callable
from dataclasses import dataclass
from datetime import UTC, datetime
from enum import StrEnum
from typing import Any

from ..auth.service import AuthService
from ..mainsystem.client import MainSystemClient, NoCheckInError
from .cards import (
    CHECKIN_ID_SYSTEM,
    NoCardError,
    Question,
    checked_answers,
    checkin_id,
    questions_from,
    response_items,
    surface,
)

logger = logging.getLogger("pattacare_mobile.checkin")

RECEIVED = (
    "Received. Your care team will review your answers. If you feel very unwell, call the hospital."
)
CANNOT_SHOW = (
    "Today's check-in cannot be shown in the app. "
    "Please call the hospital or use the check-in link it sends you."
)
NONE_TODAY = "There is no check-in for you today."
DONE_TODAY = "You have already done today's check-in. Thank you."


class CheckInState(StrEnum):
    READY = "ready"
    DONE = "done"
    NONE = "none"
    UNAVAILABLE = "unavailable"


@dataclass(frozen=True)
class TodayView:
    state: CheckInState
    message: str | None
    checkin_id: str | None = None
    a2ui: dict[str, Any] | None = None
    surgery_day: int | None = None


class QuestionsChangedError(Exception):
    """Today's questions changed after the app loaded them."""


class MissingAnswersError(Exception):
    def __init__(self, question_ids: list[str]) -> None:
        super().__init__("Required questions have no answer")
        self.question_ids = question_ids


class NoCheckInTodayError(Exception):
    """There is no check-in to answer."""


@dataclass(frozen=True)
class Received:
    submission_id: str
    saved_at: datetime
    message: str = RECEIVED


class CheckInService:
    def __init__(
        self,
        main: MainSystemClient,
        auth: AuthService,
        now: Callable[[], datetime] = lambda: datetime.now(UTC),
    ) -> None:
        self._main = main
        self._auth = auth
        self._now = now

    async def today(self, access_token: str) -> TodayView:
        patient_id = (await self._auth.me(access_token)).patient_id
        try:
            todays = await self._main.todays_checkin(patient_id)
        except NoCheckInError:
            return TodayView(CheckInState.NONE, NONE_TODAY)
        if todays.done_today:
            return TodayView(CheckInState.DONE, DONE_TODAY, surgery_day=todays.surgery_day)
        try:
            questions = questions_from(todays.questionnaire)
        except NoCardError:
            logger.warning("A check-in question has no card; the check-in is not shown in the app")
            return TodayView(CheckInState.UNAVAILABLE, CANNOT_SHOW)
        fingerprint = checkin_id(questions)
        return TodayView(
            CheckInState.READY,
            None,
            fingerprint,
            surface(questions, f"checkin-{fingerprint}"),
            todays.surgery_day,
        )

    async def submit(
        self, access_token: str, checkin: str, submission_id: str, answers: dict[str, Any]
    ) -> Received:
        """Check the answers against today's cards and hand them over. Raises
        UnusableAnswerError, MissingAnswersError, QuestionsChangedError or NoCheckInTodayError."""
        patient_id = (await self._auth.me(access_token)).patient_id
        try:
            todays = await self._main.todays_checkin(patient_id)
            questions: list[Question] = questions_from(todays.questionnaire)
        except (NoCheckInError, NoCardError) as exc:
            raise NoCheckInTodayError from exc
        if checkin_id(questions) != checkin:
            raise QuestionsChangedError
        kept, missing = checked_answers(questions, answers)
        if missing:
            raise MissingAnswersError(missing)
        response: dict[str, Any] = {
            "resourceType": "QuestionnaireResponse",
            "identifier": {"system": CHECKIN_ID_SYSTEM, "value": submission_id},
            "status": "completed",
            "subject": {"reference": f"Patient/{patient_id}"},
            "author": {"reference": f"Patient/{patient_id}"},
            "source": {"reference": f"Patient/{patient_id}"},
            "authored": self._now().astimezone(UTC).isoformat(timespec="seconds"),
            "item": response_items(questions, kept),
        }
        url = todays.questionnaire.get("url")
        if isinstance(url, str) and url:
            version = todays.questionnaire.get("version")
            response["questionnaire"] = f"{url}|{version}" if isinstance(version, str) else url
        saved = await self._main.submit(patient_id, submission_id, response)
        logger.info("Check-in handed over and saved")
        return Received(saved.submission_id, saved.saved_at)
