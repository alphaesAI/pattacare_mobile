"""The only code that talks to the main PattaCare system.

The main system owns the check-in questions and scores the answers with its rule engine, so the
app and WhatsApp check-ins are always asked and scored the same way. The API is described in
docs/main-system-api.md. Calls carry the backend's own key; the patient is identified by their
Medplum Patient ID, which this backend has already checked with the patient's token.

Error messages never contain patient details.
"""

from dataclasses import dataclass
from datetime import datetime
from typing import Any
from urllib.parse import quote

import httpx2

API = "internal/mobile/v1/"
MAX_SURGERY_DAY = 3650


class MainSystemError(Exception):
    """The main system answered with something unexpected."""


class MainSystemUnavailableError(MainSystemError):
    """The main system could not be reached, timed out, is busy, or could not save."""


class NoCheckInError(MainSystemError):
    """The patient has no check-in: unknown to the main system, or no active care episode."""


class SubmissionConflictError(MainSystemError):
    """This submission ID was already used with different answers."""


@dataclass(frozen=True)
class TodaysCheckIn:
    questionnaire: dict[str, Any]
    done_today: bool
    # Days since the operation, for the recovery road. None when the main system does not know.
    surgery_day: int | None = None


@dataclass(frozen=True)
class SavedCheckIn:
    submission_id: str
    saved_at: datetime


class MainSystemClient:
    def __init__(
        self,
        *,
        base_url: str,
        api_key: str,
        timeout_seconds: float = 10.0,
        transport: httpx2.AsyncBaseTransport | None = None,
    ) -> None:
        self._http = httpx2.AsyncClient(
            base_url=base_url.rstrip("/") + "/",
            timeout=timeout_seconds,
            transport=transport,
            follow_redirects=False,
            headers={"Authorization": f"Bearer {api_key}"},
        )

    async def aclose(self) -> None:
        await self._http.aclose()

    async def _send(self, method: str, url: str, **kwargs: Any) -> httpx2.Response:
        try:
            response = await self._http.request(method, url, **kwargs)
        except httpx2.HTTPError as exc:
            raise MainSystemUnavailableError(
                f"Main system not reachable: {type(exc).__name__}"
            ) from exc
        if response.status_code in (429, 503) or response.status_code >= 500:
            raise MainSystemUnavailableError(
                f"Main system busy or failing ({response.status_code})"
            )
        if response.status_code in (404, 410):
            raise NoCheckInError("No check-in for this patient")
        if response.status_code in (401, 403):
            raise MainSystemError(f"Main system refused the backend key ({response.status_code})")
        return response

    @staticmethod
    def _body(response: httpx2.Response) -> dict[str, Any]:
        if response.status_code != 200:
            raise MainSystemError(f"Unexpected main system response ({response.status_code})")
        try:
            body = response.json()
        except ValueError as exc:
            raise MainSystemError("Main system answer is not JSON") from exc
        if not isinstance(body, dict):
            raise MainSystemError("Main system answer is not an object")
        return body

    @staticmethod
    def _path(patient_id: str, rest: str) -> str:
        return f"{API}patients/{quote(patient_id, safe='')}/{rest}"

    async def todays_checkin(self, patient_id: str) -> TodaysCheckIn:
        """The patient's check-in questions for today, and whether today's is already done."""
        body = self._body(await self._send("GET", self._path(patient_id, "checkin")))
        questionnaire = body.get("questionnaire")
        if (
            not isinstance(questionnaire, dict)
            or questionnaire.get("resourceType") != "Questionnaire"
        ):
            raise MainSystemError("Main system answer has no Questionnaire")
        day = body.get("surgery_day")
        if type(day) is not int or not 0 <= day <= MAX_SURGERY_DAY:
            day = None  # never shown as a guess; the check-in itself does not need it
        return TodaysCheckIn(questionnaire, body.get("done_today") is True, day)

    async def submit(
        self, patient_id: str, submission_id: str, response: dict[str, Any]
    ) -> SavedCheckIn:
        """Hand over a check-in to be scored and saved. Sending the same submission ID with the
        same answers again returns the first result and saves nothing more."""
        reply = await self._send(
            "POST",
            self._path(patient_id, "checkins"),
            json={"submission_id": submission_id, "questionnaire_response": response},
        )
        if reply.status_code == 409:
            raise SubmissionConflictError("Submission ID already used with other answers")
        body = self._body(reply)
        if body.get("saved") is not True:
            raise MainSystemError("Main system did not confirm the check-in was saved")
        try:
            saved_at = datetime.fromisoformat(str(body.get("saved_at")))
        except ValueError as exc:
            raise MainSystemError("Main system gave no usable save time") from exc
        return SavedCheckIn(str(body.get("submission_id") or submission_id), saved_at)
