# Pattacare Mobile

Pattacare is an Android app for patients recovering at home after surgery. It is for patients only; the care team uses the Pattacare web dashboard.

The app has three features:

- **Device readings:** blood pressure, oxygen saturation with pulse, and weight, entered by hand or read from Health Connect.
- **Daily check-in:** recovery questions shown as A2UI cards.
- **Medication reminders:** reminders on the phone for each prescribed dose, with Taken, Skip and Missed recorded.

All health data is stored as FHIR R4 resources in Medplum.

## How it fits together

```
Android app  ──https──▶  Mobile backend  ──▶  Medplum (FHIR R4)  ◀──  Pattacare web dashboard
```

The app talks only to the mobile backend. It never holds Medplum credentials. Each patient has their own Medplum login, and Medplum's patient access policy limits them to their own records.

## Repository layout

| Folder | What it holds |
| --- | --- |
| [`backend/`](backend/) | Mobile backend (Python, FastAPI) |
| [`android/`](android/) | Android app (Kotlin, Jetpack Compose) |
| [`deploy/`](deploy/) | How to run the backend on a server |
| [`docs/`](docs/) | What we build, the decisions and why, research, each step, and the prompts |

## Status

In development. Not deployed. The backend is built first, then the Android app.

## Rules for this repository

- Never commit secrets: no passwords, tokens, keys, `.env` files or signing keystores. Settings come from environment variables; each folder will have an `.env.example` listing them.
- Never commit real patient data. Tests use made-up data only.
- `main` is the only branch.
