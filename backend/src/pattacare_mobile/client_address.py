"""The address of the phone that made the current request.

Medplum counts sign-ins per address. Without this, it would see one address for all patients:
the backend's own. `request.client` is already the phone's address, because uvicorn reads it from
the proxy in front, and only from a proxy it is told to trust (`FORWARDED_ALLOW_IPS`).
"""

import ipaddress
from contextvars import ContextVar

client_address_var: ContextVar[str | None] = ContextVar("client_address", default=None)


def valid_address(host: str | None) -> str | None:
    """The address in its usual form, or None when it is not an IP address."""
    try:
        return str(ipaddress.ip_address(host or ""))
    except ValueError:
        return None
