"""The photo of the wound, sent on its own after the answers (docs/decisions/0013).

It is saved in Medplum with the patient's own token: the picture as a Binary that belongs to the
patient, and a DocumentReference that names the check-in and the day the patient agreed. Sending
the same photo again saves nothing more.
"""

import logging
from collections.abc import AsyncIterator, Awaitable, Callable
from datetime import UTC, datetime, timedelta

from ..auth.service import AuthService
from ..medplum.client import MedplumClient
from .cards import CHECKIN_ID_SYSTEM
from .jpeg import cleaned

logger = logging.getLogger("pattacare_mobile.checkin")

MAX_BYTES = 3 * 1024 * 1024
MAX_PER_DAY = 5
PHOTO_ID_SYSTEM = "https://pattacare.com/fhir/wound-photo"
AGREED_URL = "https://pattacare.com/fhir/StructureDefinition/photo-agreed-at"
PHOTO_TYPE = {"system": "http://loinc.org", "code": "72170-4", "display": "Photographic image"}
_CLOCK_DIFFERENCE = timedelta(minutes=10)


class PhotoTooLargeError(Exception):
    """More bytes than a photo from the app ever has."""


class TooManyPhotosError(Exception):
    """One check-in a day needs one photo; far more means something is wrong."""


class NotAgreedError(Exception):
    """The patient's agreement is missing or lies in the future."""


class StoppedError(Exception):
    """The phone hung up before the photo was saved. The patient may have tapped "Stop"."""


class PhotoService:
    def __init__(
        self,
        medplum: MedplumClient,
        auth: AuthService,
        now: Callable[[], datetime] = lambda: datetime.now(UTC),
    ) -> None:
        self._medplum = medplum
        self._auth = auth
        self._now = now

    async def save(
        self,
        access_token: str,
        submission_id: str,
        agreed_at: datetime,
        chunks: AsyncIterator[bytes],
        stopped: Callable[[], Awaitable[bool]],
    ) -> None:
        """Raises NotAgreedError, TooManyPhotosError, PhotoTooLargeError, NotAPhotoError or
        StoppedError."""
        # Who is asking comes first: nobody else can make this server hold a photo in memory.
        patient = f"Patient/{(await self._auth.me(access_token)).patient_id}"
        now = self._now().astimezone(UTC)
        if agreed_at.tzinfo is None or agreed_at > now + _CLOCK_DIFFERENCE:
            raise NotAgreedError
        photo = cleaned(await _read(chunks))

        recent = await self._medplum.search(
            access_token,
            "DocumentReference",
            [
                ("subject", patient),
                ("type", f"{PHOTO_TYPE['system']}|{PHOTO_TYPE['code']}"),
                ("date", f"ge{(now - timedelta(days=1)).isoformat(timespec='seconds')}"),
                ("_count", "50"),
            ],
        )
        ids = [
            i.get("value")
            for document in recent.matches
            for i in document.get("identifier") or []
            if i.get("system") == PHOTO_ID_SYSTEM
        ]
        if submission_id in ids:
            return  # saved before; only the answer to the phone was lost
        if len(ids) >= MAX_PER_DAY:
            raise TooManyPhotosError
        # As late as possible: the whole photo can be here when the patient stops it.
        if await stopped():
            raise StoppedError

        url = await self._medplum.create_binary(access_token, photo, "image/jpeg", patient)
        await self._medplum.create(
            access_token,
            {
                "resourceType": "DocumentReference",
                "identifier": [{"system": PHOTO_ID_SYSTEM, "value": submission_id}],
                "extension": [
                    {
                        "url": AGREED_URL,
                        "valueDateTime": agreed_at.astimezone(UTC).isoformat(timespec="seconds"),
                    }
                ],
                "status": "current",
                "type": {"coding": [PHOTO_TYPE], "text": "Wound photo"},
                "subject": {"reference": patient},
                "author": [{"reference": patient}],
                "date": now.isoformat(timespec="seconds"),
                "description": "Wound photo from the daily check-in",
                "content": [{"attachment": {"contentType": "image/jpeg", "url": url}}],
                "context": {
                    "related": [
                        {
                            "type": "QuestionnaireResponse",
                            "identifier": {"system": CHECKIN_ID_SYSTEM, "value": submission_id},
                        }
                    ]
                },
            },
            if_none_exist=f"identifier={PHOTO_ID_SYSTEM}|{submission_id}",
        )
        logger.info("Wound photo saved")


async def _read(chunks: AsyncIterator[bytes]) -> bytes:
    data = bytearray()
    async for chunk in chunks:
        data += chunk
        if len(data) > MAX_BYTES:
            raise PhotoTooLargeError
    return bytes(data)
