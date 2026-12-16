# Step B8: The backend is ready for a server

- **Date:** 16 December 2026
- **Status:** Built, and practised on a computer. **Nothing is on a server.**
- **Decision:** [0012](../decisions/0012-how-the-backend-runs-on-a-server.md)
- **Guide:** [deploy/README.md](../../deploy/README.md)

## The five changes

| # | Change | Why |
| --- | --- | --- |
| 1 | Medplum gets the address of each phone | Otherwise all patients together had 5 sign-ins a minute |
| 2 | http is allowed for one named Medplum inside the server | The calls never leave the server. Everything else must use https. |
| 3 | Secrets are read from files | Environment variables are easily shown by accident |
| 4 | `/health/ready` also asks Medplum | A monitor can see when patients cannot use the app. Medplum is asked at most once in ten seconds. |
| 5 | CI can publish the image it tested, with a fingerprint. Started by hand. | The server runs exactly what was tested |

New in `deploy/`: the Docker Compose file, the Nginx site and the guide.

## The practice

Nginx with https, the backend in Docker, and a copy of Medplum in the server's version, with nine made-up patients. All of it was removed afterwards.

| Test | Result |
| --- | --- |
| 9 patients sign in twice within a minute, each from an own address | All 18 work |
| One address tries 9 patients, with a false address in each call | Stopped after 5 |
| Set up, sign in, medicines | Work |
| API docs and any other page, plain http, old TLS, a 400 KB message | Refused |
| The backend's port from the network | Closed |
| 200 calls at once from one address | 45 answered, 155 told to wait |
| Medplum stops | `/health` 200, `/health/ready` 503, a plain message for the patient. Works again by itself, and the patient stays signed in. |
| The backend crashes | Starts again by itself |
| A broken version, then going back | Back in 7 seconds. The patient stays signed in. |
| New Medplum key | Works. The old key is refused after retiring it. |
| Private words or keys in the logs | None |
| Memory | 45 MB of the 256 MB allowed |

## Found by the practice

- **Nginx refused its file.** One name was used for two things. Corrected.
- **All phones still looked like one.** The backend was in two Docker networks, and Nginx's calls came in through the wrong one, so they were not trusted. `gw_priority` corrects it. The backend now also writes a warning to its log when this happens.
- **`http://localhost.example.com` counted as "this computer"** in development, because only the start of the address was compared. Now the whole name is.

## Checks

| Check | Result |
| --- | --- |
| Style, types and tests | 344 tests, all pass |
| Deliberate faults in a separate copy | 20 of 20 caught |

## Not done

- **The image is not published yet.** The first try ran on the push, and GitHub answered "denied". Most likely the organisation does not allow new packages. An owner has to look at this. Since then, publishing starts only by hand.
- Everything on the server. Each step needs its own approval.
- Who watches `/health/ready`, and who is told when it fails.
- The check-in needs the main system ([A4](a4-checkin.md)).
