# Pattacare Mobile documentation

This folder records what we are building, how, why, and what we learned on the way. It is updated in the same commit as the work it describes.

| Document | What it holds |
| --- | --- |
| [overview.md](overview.md) | What the app is, its three features, how the parts connect, and the plan |
| [decisions/](decisions/) | One file per important decision: the problem, the options, the choice and why (Architecture Decision Records) |
| [research/](research/) | What we read before deciding, with sources |
| [steps/](steps/) | One file per step: what was done, why, how, the checks and the result |
| [main-system-api.md](main-system-api.md) | The check-in API the main PattaCare system is asked to provide (proposal) |
| [approvals.md](approvals.md) | Everything that needs management's approval, step by step, with its status |
| [prompts.md](prompts.md) | The user's instructions, word for word, in order |

## Decisions

| # | Decision | Status |
| --- | --- | --- |
| [0001](decisions/0001-patient-only-native-android-app.md) | A patient-only native Android app in Kotlin, built from scratch | Accepted |
| [0002](decisions/0002-mobile-backend-in-this-repository.md) | A small mobile backend, kept in this repository | Accepted |
| [0003](decisions/0003-use-the-shared-medplum-server.md) | Connect to the existing Medplum server, which holds test data only | Accepted |
| [0004](decisions/0004-patient-sign-in-with-medplum-accounts.md) | Patient sign-in with MRN and password, passwords kept by Medplum | Accepted |
| [0005](decisions/0005-first-devices-and-how-readings-arrive.md) | First devices: BP, oxygen with pulse, and weight, by manual entry and Health Connect | Accepted |
| [0006](decisions/0006-backend-first-tested-against-a-stand-in.md) | Backend first, tested against a stand-in Medplum until server changes are approved | Accepted |
| [0007](decisions/0007-checkin-scored-by-the-main-system.md) | The check-in is asked and scored by the main PattaCare system | Accepted |
| [0008](decisions/0008-android-app-structure.md) | The Android app's structure: shared modules now, one module per feature later | Accepted |
| [0009](decisions/0009-keeping-the-patient-signed-in-on-the-phone.md) | Keeping the patient signed in: refresh token encrypted with a Keystore key, access token in memory | Accepted |
| [0010](decisions/0010-medicines-work-offline-and-reminders-run-on-the-phone.md) | Medicines work offline, and reminders run on the phone | Accepted |
| [0011](decisions/0011-hospital-numbers-matched-exactly.md) | Hospital numbers are matched exactly; login emails come from the Patient record | Accepted |
| [0012](decisions/0012-how-the-backend-runs-on-a-server.md) | How the backend runs on a server: in Docker next to Medplum, behind Nginx | Accepted for the practice; the server waits for approval |
| [0013](decisions/0013-wound-photos.md) | Photos of the wound: agreed first, sent after the answers, never in the gallery | Accepted; use with real patients waits for approval A19 |

## Steps

| Step | What | Status |
| --- | --- | --- |
| [S0](steps/s0-repository-setup.md) | Repository setup | Done |
| [B1](steps/b1-backend-skeleton.md) | Backend skeleton with a health check | Done |
| [B3](steps/b3-patient-sign-in.md) | Patient sign-in, tested against the stand-in Medplum | Done; on the real Medplum since 15 December 2026 |
| [B4](steps/b4-medicines.md) | Medicines: prescriptions, today's doses, taken or skipped, undo | Done against the stand-in; access on the real Medplum since 15 December 2026 (A5); test prescriptions wait for A6 |
| [B5](steps/b5-device-readings.md) | Device readings: blood pressure, oxygen with pulse, weight | Done against the stand-in; access on the real Medplum since 15 December 2026 (A9) |
| [B6](steps/b6-daily-checkin.md) | Daily check-in with A2UI cards | Done against stand-ins; real use waits for approval |
| [A0](steps/a0-android-setup.md) | Android project setup: modules, theme, bottom bar, security settings, checks | Done |
| [A1](steps/a1-sign-in.md) | Sign-in screens: set up, sign in, stay signed in, sign out | Done against the stand-in |
| [B7](steps/b7-password-reset.md) | Password reset: a new code sets a new password | Done against the stand-in; real use waits for approval A17 |
| [A2](steps/a2-medicines.md) | Medicines screen and reminders, working offline | Done against the stand-in; tested on a real phone |
| [B3, part 2](steps/b3-on-the-real-medplum.md) | Sign-in on the real Medplum server (approvals A1 to A4, A17 part 2) | Done; tested on a real phone |
| [B4, part 2](steps/b4-on-the-real-medplum.md) | Medicines access on the real Medplum server (approval A5) | A5 done; A6 waiting |
| [B5, part 2](steps/b5-on-the-real-medplum.md) | Readings access on the real Medplum server (approval A9), and a fix to the A5 rule | Done |
| [A3](steps/a3-readings.md) | Readings screen: add a reading, also without internet, see all readings, delete a wrong one | Done; tested on a real phone with the real Medplum |
| [A4](steps/a4-checkin.md) | Check-in screens, part 1: the question cards, the medicine checklist and sending | Done; tested on a real phone with made-up questions; real use waits for A12 |
| [A5](steps/a5-today.md) | Today tab: the dose due now, today's check-in and the latest readings | Done; tested on a real phone with made-up medicines and questions |
| [A6](steps/a6-unreadable-replies.md) | The app stays open when it gets a reply it cannot read | Done; tested on a real phone |
| [A7](steps/a7-checkin-reminder.md) | The daily check-in reminder, with its setting in Profile | Done; tested on a real phone with made-up questions |
| [A8](steps/a8-unsent-answers.md) | Unsent answers stay when the sign-in ends by itself, and medicine answers keep the time of the tap | Done; tested on a real phone with made-up patients |
| [A9](steps/a9-pain-map-and-wound-photo.md) | Check-in screens, part 2: where it hurts, and a photo of the wound | Done; tested on a real phone with made-up patients; real use waits for A12, A19 and A20 |
| [B8](steps/b8-ready-for-a-server.md) | The backend is ready for a server: five changes and a full practice | Done on a computer; nothing is on a server |

## Rules for these documents

- Simple English.
- This repository is public. Never write passwords, tokens, keys, server addresses, server logins, security weaknesses of servers, or any patient details here.
