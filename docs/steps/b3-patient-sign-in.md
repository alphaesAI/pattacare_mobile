# Step B3: patient sign-in

- **Date:** 13 December 2026
- **Commit:** `feat(backend): add patient sign-in` (see the git history)
- **Status:** Built and tested against the stand-in Medplum. Not yet connected to the real Medplum server, which waits for management's approval.
- **Design:** [decision 0004](../decisions/0004-patient-sign-in-with-medplum-accounts.md). **Research:** [Medplum sign-in](../research/medplum-sign-in.md)

## Why

Every other feature needs to know which patient is using the app, and must show them only their own records. Sign-in comes first.

## What was built

| Part | File | What it does |
| --- | --- | --- |
| Endpoints | `api/auth.py` | `POST /v1/auth/activate`, `/v1/auth/login`, `/v1/auth/refresh`, `/v1/auth/logout`, and `GET /v1/me` |
| Sign-in rules | `auth/service.py` | One-time codes, activation, sign-in with the lock, renewal, sign-out, who is signed in |
| Codes, MRNs, passwords | `auth/codes.py` | 8-character codes without look-alike characters; keyed hash (HMAC-SHA256); MRN check (kept exactly as typed since decision 0011); hidden login email; password rules (8 to 128 characters, not only spaces) |
| Locks | `auth/limiter.py` | 5 wrong passwords in 15 minutes lock that MRN for 15 minutes; at most 10 sign-in requests per client address per minute |
| Medplum client | `medplum/client.py` | The only code that calls Medplum: the backend's own token (reused until shortly before it expires), patient search by MRN, Task search, create and update with version locking, invite, login with PKCE, token renewal, `/auth/me`, sign-out |
| Error shape | `errors.py` | Every error is `{"error": {"code", "message"}}`. Bad requests never echo what was sent, so a password cannot come back in an error. |
| Staff command | `cli.py` | `python -m pattacare_mobile.cli issue-code <MRN>` prints a new one-time code once |
| Settings | `config.py` | Medplum and sign-in settings. Production refuses to start without all of them, needs https for Medplum, and needs a code key of at least 32 characters. |

## How the one-time code is stored

As a FHIR `Task` on the patient, so no separate database is needed:

| Task field | Holds |
| --- | --- |
| `code` | `mobile-app-activation` |
| `for` | The patient |
| `identifier` | HMAC of the code (never the code itself) |
| `restriction.period.end` | Expiry, 72 hours after issue |
| extension `failed-attempts` | Wrong tries so far |
| `status` | `requested` (waiting), `in-progress` (being used), `completed` (used) or `cancelled` (replaced, expired, or 5 wrong tries) |

Using a code first moves its Task to `in-progress` with an `If-Match` version check. If two activations race, only one wins. If Medplum then refuses the password, or fails, the code goes back to `requested`, so the patient can try again.

## Safety choices

- The same answer for an unknown MRN, a wrong code and a wrong password, so nobody can find out which MRNs exist.
- A locked account is refused without asking Medplum.
- Only the backend's own Medplum account can create logins and codes. Patient data is read with the patient's own token, so Medplum's access rule applies.
- If two patients share an MRN, or the patient is inactive, no code is issued.
- Logs contain no MRN, code, password, token or login email. A test checks this across a full activation and sign-in.

## Checks

- **83 tests pass**, 63 of them new. Ruff (style and security rules), ruff format and strict mypy pass.
- The stand-in Medplum (`tests/fake_medplum.py`) follows Medplum's documented behaviour, including the PKCE check, version locking and refusing leaked passwords.
- **The tests were proven to catch faults:** with the lock switched off, the lock test failed; with codes made reusable, the single-use test failed.
- The real server was run in production mode with made-up settings: it started, the health check answered, sign-in answered a plain 503 because the made-up Medplum did not exist, and the log held only route names.
- The GitHub Docker check now passes made-up settings, because production mode needs them.

## Problems found and fixed during the step

1. **Asserts in app code.** Python skips `assert` in optimised mode, so settings checks became explicit errors.
2. **Exception names.** Renamed to end in `Error`, as the Python style checker requires.
3. **The staff command loaded the whole web app.** The Medplum client builder moved to `medplum/factory.py`.
4. **A claim that was not verified.** The README first said the old refresh token stops working after renewal. That is true of the stand-in but unconfirmed for real Medplum, so the claim was removed.

## Not done yet

- Connecting to the real Medplum and creating test patient logins. This needs management's approval, the backend's ClientApplication, the patients' ClientApplication and a patient AccessPolicy on the server.
- The checks listed under "Not confirmed yet" in the [research notes](../research/medplum-sign-in.md).
- Moving the lock and the per-address limit to Redis if the backend ever runs as more than one process.
- Trusting the proxy's forwarded address when the backend runs behind nginx (step B7).
