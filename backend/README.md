# Pattacare mobile backend

A small FastAPI service between the Pattacare Android app and Medplum.

It will handle:

- **Sign-in:** the patient enters their hospital number (MRN) and a one-time code from the hospital, creates a password, and then signs in with MRN and password. Passwords are kept by Medplum.
- **Medicines:** the patient's prescriptions (`MedicationRequest`) and each dose taken or skipped (`MedicationAdministration`).
- **Readings:** blood pressure, oxygen saturation with pulse, and weight, saved as `Observation` records.
- **Check-in:** the day's recovery questions as A2UI cards, with the answers saved as a `QuestionnaireResponse`.

Built so far: the service itself and a health check. The features above come next.

## Run it on your computer

You need [uv](https://docs.astral.sh/uv/) 0.11 or newer. It installs Python 3.13 and the exact library versions from `uv.lock`.

```bash
cd backend
cp .env.example .env
uv sync
uv run uvicorn pattacare_mobile.main:app --reload --port 8010
```

Then open http://127.0.0.1:8010/health. The API docs are at http://127.0.0.1:8010/docs, outside production only.

## Checks

Run these before every commit. GitHub runs them too, on every push.

```bash
uv run ruff format --check .   # formatting
uv run ruff check .            # code and security rules
uv run mypy                    # types
uv run pytest                  # tests
```

## Docker

```bash
docker build -t pattacare-mobile-backend .
docker run --rm -p 8010:8000 pattacare-mobile-backend
```

The image runs as a non-root user with `PATTACARE_ENVIRONMENT=production`.

## Settings

All settings are environment variables starting with `PATTACARE_`. `.env.example` lists them.

| Variable | Default | Meaning |
| --- | --- | --- |
| `PATTACARE_ENVIRONMENT` | `development` | `development`, `test` or `production`. Production hides the API docs. |
| `PATTACARE_LOG_LEVEL` | `INFO` | `DEBUG`, `INFO`, `WARNING` or `ERROR` |

## Privacy in logs

Logs are JSON, one line per event. A request is logged with its route template (for example `/v1/patients/{patient_id}`), its status and its duration, never the real path, query string, headers or body. HTTP client libraries are kept at WARNING so they do not log full URLs. Only allow-listed fields can be added to a log line.
