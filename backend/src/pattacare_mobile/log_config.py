"""JSON logs that never contain patient data.

Each request is logged with its route *template* (e.g. `/v1/patients/{patient_id}`), never the
real path, query string, headers or body, because those can carry identifiers or health data.
"""

import json
import logging
import sys
from contextvars import ContextVar
from datetime import UTC, datetime
from typing import Any

request_id_var: ContextVar[str | None] = ContextVar("request_id", default=None)

# Extra fields a log call may attach with `extra={...}`. Anything else is dropped, so a careless
# `extra={"patient": ...}` cannot leak into the logs.
QUIET_LIBRARY_LOGGERS = ("httpx", "httpx2", "httpcore")

ALLOWED_EXTRA_FIELDS = frozenset({"method", "route", "status_code", "duration_ms"})


class JsonFormatter(logging.Formatter):
    def format(self, record: logging.LogRecord) -> str:
        entry: dict[str, Any] = {
            "time": datetime.fromtimestamp(record.created, UTC).isoformat(timespec="milliseconds"),
            "level": record.levelname,
            "logger": record.name,
            "message": record.getMessage(),
        }
        request_id = request_id_var.get()
        if request_id:
            entry["request_id"] = request_id
        for field in ALLOWED_EXTRA_FIELDS:
            if field in record.__dict__:
                entry[field] = record.__dict__[field]
        if record.exc_info:
            entry["traceback"] = self.formatException(record.exc_info)
        return json.dumps(entry, ensure_ascii=False)


def configure_logging(level: str) -> None:
    handler = logging.StreamHandler(sys.stdout)
    handler.setFormatter(JsonFormatter())
    root = logging.getLogger()
    root.handlers[:] = [handler]
    root.setLevel(level)
    # Uvicorn's access log prints raw paths and query strings; our middleware logs requests.
    logging.getLogger("uvicorn.access").disabled = True
    # HTTP client libraries log full URLs at INFO, which would include patient IDs sent to Medplum.
    for name in QUIET_LIBRARY_LOGGERS:
        logging.getLogger(name).setLevel(logging.WARNING)
