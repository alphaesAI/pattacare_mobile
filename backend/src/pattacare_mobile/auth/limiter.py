"""Locks and rate limits for sign-in.

Kept in memory, which is right for one backend process. If the backend ever runs as several
processes or machines, these must move to a shared store such as Redis, or limits multiply.
"""

import time
from collections import deque
from collections.abc import Callable


class FailureLock:
    """After `max_failures` wrong passwords for one key (an MRN) within `lock_seconds`, lock the
    key for `lock_seconds`. Older wrong tries are forgotten."""

    def __init__(
        self, max_failures: int, lock_seconds: float, clock: Callable[[], float] = time.monotonic
    ) -> None:
        self._max = max_failures
        self._lock_seconds = lock_seconds
        self._clock = clock
        self._failures: dict[str, deque[float]] = {}
        self._locked_until: dict[str, float] = {}

    def seconds_locked(self, key: str) -> int:
        """Seconds left on the lock, or 0 when not locked."""
        until = self._locked_until.get(key)
        if until is None:
            return 0
        left = until - self._clock()
        if left <= 0:
            del self._locked_until[key]
            return 0
        return max(1, int(left + 0.999))

    def record_failure(self, key: str) -> None:
        now = self._clock()
        failures = self._failures.setdefault(key, deque())
        while failures and failures[0] <= now - self._lock_seconds:
            failures.popleft()
        failures.append(now)
        if len(failures) >= self._max:
            self._locked_until[key] = now + self._lock_seconds
            del self._failures[key]
        if len(self._failures) > 10_000:
            self._prune(now)

    def reset(self, key: str) -> None:
        self._failures.pop(key, None)
        self._locked_until.pop(key, None)

    def _prune(self, now: float) -> None:
        old = [k for k, v in self._failures.items() if not v or v[-1] <= now - self._lock_seconds]
        for key in old:
            del self._failures[key]
        for key in [k for k, until in self._locked_until.items() if until <= now]:
            del self._locked_until[key]


class RateLimit:
    """At most `limit` events per key in a sliding window of `window_seconds`."""

    def __init__(
        self, limit: int, window_seconds: float, clock: Callable[[], float] = time.monotonic
    ) -> None:
        self._limit = limit
        self._window = window_seconds
        self._clock = clock
        self._events: dict[str, deque[float]] = {}

    def allow(self, key: str) -> bool:
        now = self._clock()
        events = self._events.setdefault(key, deque())
        while events and events[0] <= now - self._window:
            events.popleft()
        if len(events) >= self._limit:
            return False
        events.append(now)
        if len(self._events) > 10_000:
            self._prune(now)
        return True

    def _prune(self, now: float) -> None:
        for key in [k for k, v in self._events.items() if not v or v[-1] <= now - self._window]:
            del self._events[key]
