# 0006. Backend first, tested against a stand-in Medplum until server changes are approved

- **Status:** Accepted
- **Date:** 13 December 2026

## Context

The app cannot work without the backend's sign-in and data endpoints. Changes on the Medplum server, such as accounts, access rules and test prescriptions, need management's approval, and server setup issues were reported to management first.

## Decision

Build the **backend first**, then the Android app. While server changes wait for approval, backend code is written and tested against a **stand-in Medplum inside the automatic tests**: a fake that answers like Medplum. It is not a second Medplum server.

## Why

- Work continues without waiting for the server.
- Tests run fast and never change real data.

## Consequences

- When approval comes, each feature is also tested end to end against the real Medplum with test patients.
- Differences between the stand-in and real Medplum are found at that point, so the stand-in follows Medplum's documented behaviour closely.
