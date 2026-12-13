# Step B1: backend skeleton with a health check

- **Date:** 13 December 2026
- **Commit:** `095b4c3 feat(backend): add the service skeleton with a health check`
- **Status:** Done, pushed to `main`, GitHub checks passed

## Why

Every later feature needs the same base: settings, safe logging, safety headers, error handling, tests and automatic checks. Building it once, first, keeps the feature steps small and consistent.

## What was built

| Part | What it does |
| --- | --- |
| `GET /health` | Returns `{"status": "ok", "version": "0.1.0"}` for Docker and the server |
| Settings (`config.py`) | Read from `PATTACARE_*` environment variables or a private `.env`; unknown values are refused; `.env.example` lists the names |
| Logging (`log_config.py`) | One JSON line per event. A request is logged with its route template, method, status and duration only. Extra log fields must be on an allow list. HTTP client libraries are kept at WARNING. |
| Middleware (`middleware.py`) | A request ID on every response; `Cache-Control: no-store` and other safety headers; a plain `Internal server error` with no internal details |
| Production mode | The API docs (`/docs`, `/openapi.json`) are switched off |
| `Dockerfile` | Pinned base image, locked dependencies, non-root user, built-in health check |
| `uv.lock` | Exact versions of every library |
| `.github/workflows/backend.yml` | On each push: formatting, lint and security rules (ruff), strict types (mypy), tests (pytest), and building and starting the Docker image. Actions are pinned to exact commits. |

## How

Python 3.13, FastAPI, pydantic-settings and uvicorn; uv for dependencies; a `src/` package layout; an app factory (`create_app`) so tests can build the app with their own settings.

## Checks

- 16 tests pass. Ruff, ruff format and strict mypy pass.
- The real server was run in production mode: health check OK, `/docs` returns 404, all safety headers present, and an MRN sent in the address did not appear in the log.
- Docker could not run on the development computer without admin rights, so GitHub built and started the image instead. It passed.

## Problems found and fixed during the step

1. **Patient IDs could have leaked into logs.** The HTTP client library logs full URLs at INFO, which would include patient IDs once the backend calls Medplum. Those library loggers are now set to WARNING, and a test checks that an MRN and name in a URL never reach the log.
2. **Wrong route name in logs.** The first way of finding the route template missed routes inside routers, so the real server logged `unmatched` while the tests passed. The middleware now reads the route the router recorded, and the test uses a router like the real app.
3. **Test library warning.** The test client now asks for `httpx2` instead of `httpx`, so the project switched.
