# Running the mobile backend on a server

The backend runs in Docker, next to the Medplum that is already there. Nginx on the server receives the phones' https calls and passes them on.

```
Phone ──https──▶ Nginx ──▶ backend (only open inside the server) ──▶ Medplum
```

**Nothing here installs itself.** Every step on a server needs approval first. All of it was practised on a computer with a copy of Medplum ([docs/steps/b8-ready-for-a-server.md](../docs/steps/b8-ready-for-a-server.md)).

## What is needed

- Docker 28 or newer and Docker Compose 2.33 or newer (`gw_priority` in `compose.yml`)
- Nginx, and a domain name of its own with an https certificate
- About 256 MB of free memory

| File | What it is |
| --- | --- |
| `compose.yml` | How the backend runs |
| `.env.example` | Which image, which network, which port |
| `backend.env.example` | The backend's settings without secrets |
| `nginx/pattacare-mobile.conf` | The Nginx site |

`.env`, `backend.env` and `secrets/` are never committed.

## First time

1. Copy this folder to the server. Copy `.env.example` to `.env` and `backend.env.example` to `backend.env`, and fill them in. `docker network ls` shows Medplum's network. Check that nothing uses the port and the `172.30.99.0/24` network.
2. Make the two secret files. The container's user is 10001, and only it may read them:
   ```bash
   mkdir -m 700 secrets
   python3 -c "import secrets; print(secrets.token_urlsafe(48))" > secrets/pattacare_activation_code_key
   nano secrets/pattacare_medplum_admin_client_secret   # paste the key; do not type it in a command
   sudo chown 10001:10001 secrets/pattacare_*
   sudo chmod 400 secrets/pattacare_*
   ```
3. Start it, and look at both checks:
   ```bash
   docker compose up -d --wait
   curl http://127.0.0.1:8020/health         # this service runs
   curl http://127.0.0.1:8020/health/ready   # Medplum answers too
   ```
4. Put the Nginx file in place with the real domain name. `sudo nginx -t` must say "successful" before `sudo systemctl reload nginx`.
5. From outside, open `https://<domain>/health/ready`. Then look at `docker compose logs`. The line "The proxy in front is not trusted" must **not** be there: with it, all phones share one sign-in limit.

## A new version

1. Publish the image: on GitHub, Actions → "Backend checks" → "Run workflow" on `main`. It runs all checks first.
2. In `.env`, copy `BACKEND_IMAGE` to `PREVIOUS_BACKEND_IMAGE`. Then set `BACKEND_IMAGE` to the new image with its fingerprint (`…@sha256:…`), from the summary of that run.
3. `docker compose up -d --wait`. Patients cannot reach the backend for some seconds. They stay signed in.

## Going back

Set `BACKEND_IMAGE` to the value of `PREVIOUS_BACKEND_IMAGE`, then `docker compose up -d --wait`. The backend keeps no data of its own, so nothing is lost. It took 7 seconds in the practice.

## Changing the Medplum key

1. In Medplum, rotate the client's secret. The old one still works for now.
2. Put the new one in its file, then `docker compose up -d --force-recreate --wait`, and test a sign-in.
3. In Medplum, retire the old secret. **Only now is the old key useless.**

A new `pattacare_activation_code_key` makes all unused one-time codes useless. Patients who are set up notice nothing.

## A one-time code for a patient

```bash
docker compose exec backend python -m pattacare_mobile.cli issue-code <MRN>
```

## Removing it

`docker compose down`, and take the Nginx file away. Medplum is not touched.
