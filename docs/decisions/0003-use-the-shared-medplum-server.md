# 0003. Connect to the existing Medplum server, which holds test data only

- **Status:** Accepted
- **Date:** 13 December 2026

## Context

Pattacare already runs a Medplum server (FHIR R4) that the web dashboard uses. A read-only check on 13 December 2026 showed it holds test data only: 19 test patients, no prescriptions and no patient logins. Medplum 5.2.18 was running and healthy. The findings about the server's setup were shared privately with management and are not recorded here.

## Options

1. Run a separate Medplum on the developer's computer for development.
2. Create a separate test project inside the existing Medplum.
3. Use the existing Medplum and its existing project.

## Decision

Option 3, as the user decided: use the existing Medplum and its existing data for development and testing. No local Medplum and no new project.

## Why

- Its data is already test data.
- The app is tested against the same setup the web dashboard uses, so the care team sees the results.

## Consequences

- Every first change on the server, such as accounts, access rules or test prescriptions, is shown to the user and needs approval before it is made.
- Automatic tests never touch the server. They use a stand-in Medplum inside the tests (see decision 0006).
