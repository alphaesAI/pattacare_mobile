# 0002. A small mobile backend, kept in this repository

- **Status:** Accepted
- **Date:** 13 December 2026

## Context

The app needs a service between the phone and Medplum: for sign-in, for checking readings, and so the app never holds Medplum credentials. The existing Pattacare backend serves the web dashboard and lives in a different repository. The user wants all mobile work pushed only to `alphaesAI/pattacare_mobile`.

## Options

- **A.** A new small backend in this repository, next to the Android app.
- **B.** Add mobile endpoints to the existing Pattacare backend, in the other repository.
- **C.** The app talks to Medplum directly, with no backend.

## Decision

Option A. The repository has two folders: `backend/` and `android/`. The backend uses Python and FastAPI, like the existing backend.

## Why

- All mobile work stays in one repository, as the user asked.
- The mobile backend stays small and focused on patients, and can be released separately from the web dashboard.
- Python and FastAPI match the existing backend, so the team already knows them.
- Compared with C, a backend keeps admin-level Medplum access off the phone, and gives one place for checks, rate limits and safe logging.

## Consequences

- One more service to run on the server, next to Medplum (step B7).
- Logic the web backend already has, such as check-in risk rules, will be called from the existing backend rather than copied, so there is one source of truth.
