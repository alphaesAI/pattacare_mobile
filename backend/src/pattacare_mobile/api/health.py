"""Liveness check used by Docker and the server to see that the service is up."""

from typing import Literal

from fastapi import APIRouter
from pydantic import BaseModel

from .. import __version__

router = APIRouter(tags=["health"])


class Health(BaseModel):
    status: Literal["ok"]
    version: str


@router.get("/health")
async def health() -> Health:
    return Health(status="ok", version=__version__)
