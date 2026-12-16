"""Health checks.

- `/health`: this service runs. Docker uses it.
- `/health/ready`: patients can use it, because Medplum answers too. A monitor outside uses it.
  Docker does not: restarting this service would not repair Medplum.
"""

import asyncio
import time
from collections.abc import Awaitable, Callable
from typing import Literal

from fastapi import APIRouter, Request, Response
from pydantic import BaseModel

from .. import __version__

router = APIRouter(tags=["health"])

READY_CACHE_SECONDS = 10.0


class Health(BaseModel):
    status: Literal["ok"]
    version: str


class Ready(BaseModel):
    status: Literal["ok", "unavailable"]


class ReadyCheck:
    """Asks at most once in ten seconds, so this open address cannot be used to load Medplum."""

    def __init__(
        self, ask: Callable[[], Awaitable[bool]], clock: Callable[[], float] = time.monotonic
    ) -> None:
        self._ask = ask
        self._clock = clock
        self._lock = asyncio.Lock()
        self._answer = False
        self._asked_at: float | None = None

    async def __call__(self) -> bool:
        async with self._lock:
            now = self._clock()
            if self._asked_at is None or now - self._asked_at >= READY_CACHE_SECONDS:
                self._answer = await self._ask()
                self._asked_at = self._clock()
            return self._answer


@router.get("/health")
async def health() -> Health:
    return Health(status="ok", version=__version__)


@router.get("/health/ready")
async def ready(request: Request, response: Response) -> Ready:
    check: ReadyCheck | None = request.app.state.ready_check
    if check is not None and await check():
        return Ready(status="ok")
    response.status_code = 503
    return Ready(status="unavailable")
