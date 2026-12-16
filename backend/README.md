# Pattacare mobile backend

A small FastAPI service between the Pattacare Android app and Medplum.

It will handle:

- **Sign-in:** the patient enters their hospital number (MRN) and a one-time code from the hospital, creates a password, and then signs in with MRN and password. Passwords are kept by Medplum.
- **Medicines:** the patient's prescriptions (`MedicationRequest`) and each dose taken or skipped (`MedicationAdministration`).
- **Readings:** blood pressure, oxygen saturation with pulse, and weight, saved as `Observation` records.
- **Check-in:** the day's recovery questions as A2UI cards, with the answers saved as a `QuestionnaireResponse`.

Built so far: the service, a health check, patient sign-in, medicines, device readings and the daily check-in.

## Sign-in endpoints

| Method and path | What it does |
| --- | --- |
| `POST /v1/auth/activate` | First time: `mrn`, one-time `code` and a new `password`. Creates the patient's Medplum login and returns tokens. |
| `POST /v1/auth/login` | `mrn` and `password`. Returns tokens. Locked for 15 minutes after 5 wrong passwords. |
| `POST /v1/auth/refresh` | `refresh_token`. Returns new tokens, so the patient stays signed in. |
| `POST /v1/auth/logout` | With `Authorization: Bearer <access token>`. Ends the session in Medplum. |
| `GET /v1/me` | With `Authorization: Bearer <access token>`. Returns the signed-in patient's ID, name and MRN. |

Errors always look like `{"error": {"code": "...", "message": "..."}}`. Messages are written for the patient and never reveal whether the MRN, the code or the password was wrong.

## Medicine endpoints

All need `Authorization: Bearer <access token>`. Medplum is called with the patient's own token, so a patient only ever sees their own records.

| Method and path | What it does |
| --- | --- |
| `GET /v1/medicines` | Active prescriptions: name, dose, instructions, daily dose times, start and end |
| `GET /v1/medicines/today` | Today's doses in time order. Status: `upcoming`, `due`, `taken`, `taken_late`, `skipped` or `missed` |
| `POST /v1/medicines/doses` | `dose_id`, `answer` (`taken` or `skipped`) and an optional `skip_reason`. Sending the same answer twice saves one record. |
| `DELETE /v1/medicines/doses/{dose_id}/answer` | Undo an answer within 10 minutes |

A dose counts as missed 60 minutes after its time with no answer. It can still be recorded as taken until the end of that day, and is then shown as `taken_late`. A dose can be recorded from 2 hours before its time.

## Reading endpoints

All need `Authorization: Bearer <access token>` and use the patient's own token with Medplum.

| Method and path | What it does |
| --- | --- |
| `POST /v1/readings` | Save 1 to 100 readings: `blood_pressure` (`systolic`, `diastolic`, optional `pulse`), `oxygen` (`spo2`, optional `pulse`), `pulse` (`bpm`) or `weight` (`kg`). Each has a `client_id`, `measured_at` with a time zone, and a `source` (`manual` or `health_connect`). Each gets its own result: `saved`, `already_saved` or `refused` with a reason. |
| `GET /v1/readings?type=&days=30` | Readings, newest first, including ones taken at the hospital (`source: clinic`) |
| `GET /v1/readings/rules` | The limits, usual ranges and out-of-range message, so the phone can check a reading without internet |
| `DELETE /v1/readings/{id}` | Delete a wrong typed reading within 10 minutes |

Readings are FHIR vital-sign `Observation`s with LOINC codes. Impossible values are refused. Values outside the usual range are saved, marked high or low, and answered with "This is outside the usual range. If you feel unwell, call the hospital." The high/low ranges are a draft until a doctor confirms them.

## Check-in endpoints

All need `Authorization: Bearer <access token>`. The questions and the scoring belong to the main PattaCare system, reached through its check-in API ([docs/main-system-api.md](../docs/main-system-api.md)).

| Method and path | What it does |
| --- | --- |
| `GET /v1/checkin/today` | `state`: `ready` with one A2UI 1.0 message holding today's cards, or `done`, `none` or `unavailable` with a message. `surgery_day` when the main system sends it. |
| `POST /v1/checkin` | `checkin_id` (from today), a one-time `submission_id` made by the phone, and the `answers`. Says `received` only when the main system saved it. Sending again saves once. |

## Give a patient a one-time code

Staff run this on the server, with the settings in place:

```bash
uv run python -m pattacare_mobile.cli issue-code <MRN>
```

Type the MRN exactly as the hospital stores it, with the same capital and small letters: `abc123456` and `ABC123456` are different patients. It prints the code once, for example `K7QM-3HXP`, valid for 72 hours and single use. Any earlier unused code for the patient stops working. Only a keyed hash of the code is stored, in a Medplum `Task` on the patient.

## Health checks

| Path | What it says |
| --- | --- |
| `GET /health` | This service runs |
| `GET /health/ready` | Patients can use it, because Medplum answers too. Otherwise 503. Medplum is asked at most once in ten seconds. |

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

The image runs as a non-root user with `PATTACARE_ENVIRONMENT=production`. How to run it on a server: [deploy/README.md](../deploy/README.md).

## Settings

All settings are environment variables starting with `PATTACARE_`. `.env.example` lists them. Any of them can also be a file in `/run/secrets`, named like the variable in small letters. On a server the secrets are files. A variable wins over a file.

| Variable | Default | Meaning |
| --- | --- | --- |
| `PATTACARE_ENVIRONMENT` | `development` | `development`, `test` or `production`. Production hides the API docs. |
| `PATTACARE_LOG_LEVEL` | `INFO` | `DEBUG`, `INFO`, `WARNING` or `ERROR` |
| `PATTACARE_MEDPLUM_*` | none | Medplum address, project, the patients' sign-in client, the backend's own client and secret, and the patient access policy. See `.env.example`. |
| `PATTACARE_MEDPLUM_INTERNAL_HOST` | none | Medplum's name inside Docker, when it runs on the same server. http is then allowed for exactly this name. |
| `FORWARDED_ALLOW_IPS` | `127.0.0.1` | The address of the proxy in front (read by uvicorn). Only its `X-Forwarded-For` is trusted. |
| `PATTACARE_MRN_SYSTEM` | none | Identifier system of the MRN on Patient records |
| `PATTACARE_PATIENT_EMAIL_DOMAIN` | `patients.pattacare.com` | Domain of the hidden login email |
| `PATTACARE_ACTIVATION_CODE_KEY` | none | Secret for hashing one-time codes, at least 32 characters |
| `PATTACARE_ACTIVATION_CODE_TTL_HOURS` | `72` | How long a one-time code works |
| `PATTACARE_ACTIVATION_CODE_MAX_ATTEMPTS` | `5` | Wrong tries before a code is cancelled |
| `PATTACARE_LOGIN_MAX_FAILURES` / `PATTACARE_LOGIN_LOCK_MINUTES` | `5` / `15` | Wrong passwords before a lock, and its length |
| `PATTACARE_AUTH_REQUESTS_PER_IP_PER_MINUTE` | `10` | Sign-in requests allowed per client address per minute |
| `PATTACARE_HOSPITAL_TIMEZONE` | `Asia/Kolkata` | Time zone that prescription dose times are read in |
| `PATTACARE_DOSE_MISSED_AFTER_MINUTES` | `60` | Minutes after a dose's time before it counts as missed |
| `PATTACARE_DOSE_EARLY_MINUTES` | `120` | Minutes before a dose's time that it may be recorded |
| `PATTACARE_DOSE_ANSWER_MAX_AGE_DAYS` | `3` | How old an answer may be when it arrives |
| `PATTACARE_DOSE_UNDO_MINUTES` | `10` | Minutes after answering that the answer may be undone |
| `PATTACARE_READING_MANUAL_MAX_AGE_DAYS` | `7` | How old a typed reading may be |
| `PATTACARE_READING_SYNC_MAX_AGE_DAYS` | `30` | How old a Health Connect reading may be |
| `PATTACARE_READING_DELETE_MINUTES` | `10` | Minutes after saving that a typed reading may be deleted |
| `PATTACARE_MAIN_API_BASE_URL` / `PATTACARE_MAIN_API_KEY` | none | The main PattaCare system's check-in API and the backend's key for it (at least 32 characters). Without them the check-in answers 503. |
| `PATTACARE_MAIN_API_TIMEOUT_SECONDS` | `10` | How long to wait for the main system |

Without the Medplum and sign-in settings the service starts, but sign-in answers 503. In production every one of them is required, and the service refuses to start without them.

## Limits to know

- The sign-in lock and the per-address limit are kept in memory. That is right for one backend process. Running several processes needs a shared store such as Redis.
- Behind a proxy, `FORWARDED_ALLOW_IPS` must name it. Otherwise all phones look like one, and the log says so.
- Phones behind one shared address, such as a hospital's Wi-Fi, share Medplum's limit of 5 sign-ins a minute.

## Privacy in logs

Logs are JSON, one line per event. A request is logged with its route template (for example `/v1/patients/{patient_id}`), its status and its duration, never the real path, query string, headers or body. HTTP client libraries are kept at WARNING so they do not log full URLs. Only allow-listed fields can be added to a log line.
