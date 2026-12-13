# Step S0: repository setup

- **Date:** 13 December 2026
- **Commit:** `46128ef chore: set up the repository`
- **Status:** Done, pushed to `main`

## Why

A clean, empty project with safe defaults before any code, so secrets and build files can never be committed by mistake.

## What was done

| File | Purpose |
| --- | --- |
| `README.md` | What the app is, how the parts connect, the repository rules |
| `backend/README.md`, `android/README.md` | What each part will hold |
| `.gitignore` | Blocks secrets (`.env`, signing keys, `local.properties`), database dumps and build output |
| `.gitattributes` | Same line endings on Windows and Linux |
| `.editorconfig` | Same formatting in every editor |

The folder was created at `pattacare_mobile`, on branch `main`, and linked to `github.com/alphaesAI/pattacare_mobile` without any password in the link.

## Checks

The ignore rules were tested with sample names: `.env`, `backend/.env`, `local.properties`, `release.jks`, `backup.sql.gz`, Python caches and `.apk` files are blocked; `.env.example` and normal code are allowed.

## Notes

- Automatic GitHub checks were moved to step B1, because there was no code to check yet.
- No licence file was added, so the code is "all rights reserved".
- The GitHub token is used only for the push command and is not saved.
- The repository turned out to be public. Documents and code must stay free of secrets and server details.
