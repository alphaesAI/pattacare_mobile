"""Request ID, safe request logging, security headers and the catch-all error response."""

import logging
import re
import time
import uuid
from collections.abc import Awaitable, Callable

from fastapi import Request, Response
from fastapi.responses import JSONResponse

from .client_address import client_address_var, valid_address
from .log_config import request_id_var

logger = logging.getLogger("pattacare_mobile.requests")

REQUEST_ID_HEADER = "X-Request-ID"
_SAFE_REQUEST_ID = re.compile(r"^[A-Za-z0-9-]{8,64}$")

SECURITY_HEADERS = {
    # Health data must not be stored by phones, proxies or browsers.
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
    "X-Frame-Options": "DENY",
}


def _warn_if_proxy_not_trusted(request: Request) -> None:
    """A proxy named a phone, but uvicorn did not believe it: then all phones look like one, and
    sign-in stops for everybody after a few patients. Said once, so the log is not flooded."""
    state = request.app.state
    named = request.headers.get("x-forwarded-for")
    host = request.client.host if request.client else ""
    if named and host not in named and not getattr(state, "proxy_warning_given", False):
        state.proxy_warning_given = True
        logger.warning("The proxy in front is not trusted: set FORWARDED_ALLOW_IPS to its address")


def _request_id(request: Request) -> str:
    incoming = request.headers.get(REQUEST_ID_HEADER, "")
    return incoming if _SAFE_REQUEST_ID.fullmatch(incoming) else uuid.uuid4().hex


def _route_template(request: Request) -> str:
    """The matched route's template, recorded by the router while it handled the request."""
    route = request.scope.get("route")
    template = getattr(route, "path_format", None) or getattr(route, "path", None)
    return str(template) if template else "unmatched"


async def request_context(
    request: Request, call_next: Callable[[Request], Awaitable[Response]]
) -> Response:
    request_id = _request_id(request)
    token = request_id_var.set(request_id)
    address_token = client_address_var.set(
        valid_address(request.client.host if request.client else None)
    )
    started = time.perf_counter()
    _warn_if_proxy_not_trusted(request)
    try:
        try:
            response = await call_next(request)
        except Exception:
            logger.exception("Unhandled error", extra={"route": _route_template(request)})
            response = JSONResponse(
                status_code=500,
                content={"detail": "Internal server error", "request_id": request_id},
            )
        response.headers[REQUEST_ID_HEADER] = request_id
        response.headers.update(SECURITY_HEADERS)
        logger.info(
            "Request finished",
            extra={
                "method": request.method,
                "route": _route_template(request),
                "status_code": response.status_code,
                "duration_ms": round((time.perf_counter() - started) * 1000, 1),
            },
        )
        return response
    finally:
        client_address_var.reset(address_token)
        request_id_var.reset(token)
