# 0012. How the backend runs on a server

- **Status:** Accepted for the practice. Nothing is on a server yet; that needs its own approval.
- **Date:** 16 December 2026

## Context

Until now the backend ran only on a developer's computer. On a server, next to Medplum, five things were missing. The most important one: Medplum allows 5 sign-ins a minute from one address. Through the backend, all patients would have had the same address.

## Options for the sign-in limit

1. **Turn Medplum's limit off for the backend.** Simple, but a guard is gone.
2. **Tell Medplum the address of each phone.** The limit stays, and counts each phone alone.

## Decision

- **Option 2.** Nginx names the phone's address, the backend believes only Nginx, and passes the address on to Medplum.
- **Docker, next to Medplum.** The backend joins Medplum's network. http is allowed for one named computer inside it, and nowhere else.
- **Secrets in files**, readable only by the backend, not in environment variables.
- **The image is built once by CI**, after the tests, and run by its fingerprint. Publishing it starts only by hand, when a new version is meant for a server.
- **Two health checks:** `/health` (this service) and `/health/ready` (Medplum too).

## Consequences

- Phones behind one shared address, such as a hospital's Wi-Fi, still share the limit of 5 sign-ins a minute. This matters when many patients are set up together on the ward. Staying signed in does not count.
- One backend process is enough for now. Several would need a shared store for the sign-in lock.
- Docker 28 and Compose 2.33 or newer are needed.
