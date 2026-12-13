# Pattacare mobile backend

A small FastAPI service between the Pattacare Android app and Medplum.

It will handle:

- **Sign-in:** the patient enters their hospital number (MRN) and a one-time code from the hospital, creates a password, and then signs in with MRN and password. Passwords are kept by Medplum.
- **Medicines:** the patient's prescriptions (`MedicationRequest`) and each dose taken or skipped (`MedicationAdministration`).
- **Readings:** blood pressure, oxygen saturation with pulse, and weight, saved as `Observation` records.
- **Check-in:** the day's recovery questions as A2UI cards, with the answers saved as a `QuestionnaireResponse`.

Built so far: the service, a health check and patient sign-in. Medicines, readings and check-in come next.

## Sign-in endpoints

| Method and path | What it does |
| --- | --- |
| `POST /v1/auth/activate` | First time: `mrn`, one-time `code` and a new `password`. Creates the patient's Medplum login and returns tokens. |
| `POST /v1/auth/login` | `mrn` and `password`. Returns tokens. Locked for 15 minutes after 5 wrong passwords. |
| `POST /v1/auth/refresh` | `refresh_token`. Returns new tokens, so the patient stays signed in. |
| `POST /v1/auth/logout` | With `Authorization: Bearer <access token>`. Ends the session in Medplum. |
| `GET /v1/me` | With `Authorization: Bearer <access token>`. Returns the signed-in patient's ID, name and MRN. |

Errors always look like `{"error": {"code": "...", "message": "..."}}`. Messages are written for the patient and never reveal whether the MRN, the code or the password was wrong.

## Give a patient a one-time code

Staff run this on the server, with the settings in place:

```bash
uv run python -m pattacare_mobile.cli issue-code <MRN>
```

It prints the code once, for example `K7QM-3HXP`, valid for 72 hours and single use. Any earlier unused code for the patient stops working. Only a keyed hash of the code is stored, in a Medplum `Task` on the patient.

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
| `PATTACARE_MEDPLUM_*` | none | Medplum address, project, the patients' sign-in client, the backend's own client and secret, and the patient access policy. See `.env.example`. |
| `PATTACARE_MRN_SYSTEM` | none | Identifier system of the MRN on Patient records |
| `PATTACARE_PATIENT_EMAIL_DOMAIN` | `patients.pattacare.com` | Domain of the hidden login email |
| `PATTACARE_ACTIVATION_CODE_KEY` | none | Secret for hashing one-time codes, at least 32 characters |
| `PATTACARE_ACTIVATION_CODE_TTL_HOURS` | `72` | How long a one-time code works |
| `PATTACARE_ACTIVATION_CODE_MAX_ATTEMPTS` | `5` | Wrong tries before a code is cancelled |
| `PATTACARE_LOGIN_MAX_FAILURES` / `PATTACARE_LOGIN_LOCK_MINUTES` | `5` / `15` | Wrong passwords before a lock, and its length |
| `PATTACARE_AUTH_REQUESTS_PER_IP_PER_MINUTE` | `10` | Sign-in requests allowed per client address per minute |

Without the Medplum and sign-in settings the service starts, but sign-in answers 503. In production every one of them is required, and the service refuses to start without them.

## Limits to know

- The sign-in lock and the per-address limit are kept in memory. That is right for one backend process. Running several processes needs a shared store such as Redis.
- Behind a reverse proxy, the per-address limit sees the proxy's address unless uvicorn is told to trust the proxy's forwarded headers. This is set up when the backend moves to the server.

## Privacy in logs

Logs are JSON, one line per event. A request is logged with its route template (for example `/v1/patients/{patient_id}`), its status and its duration, never the real path, query string, headers or body. HTTP client libraries are kept at WARNING so they do not log full URLs. Only allow-listed fields can be added to a log line.
