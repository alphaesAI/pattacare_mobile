# 0010. Medicines work offline, and reminders run on the phone

- **Status:** Accepted
- **Date:** 14 December 2026

## Context

Patients must take medicines on time for weeks after surgery. Many are at home with a weak or no mobile signal, and their phones save battery hard. A reminder that needs the internet, or a "Taken" button that fails without signal, would let patients down at the moment that matters.

The backend (step [B4](../steps/b4-medicines.md)) already has the medicine list, today's doses, and "taken", "skipped" and "undo".

## Options

1. **Online only.** The screen asks the backend every time; reminders are sent by the server as push messages. Simple, but no signal means no screen, no answer and no reminder. Push also needs Firebase and a server change.
2. **Offline first, reminders on the phone.** The phone keeps the medicine list and answers in a small database, works out today's doses itself, and sets its own alarms. Answers given without internet are saved and sent later.
3. **Option 2 with server push as a backup.** More reliable on some phones, but needs Firebase, a server change and an approval. It can be added later.

## Decision

Option 2:

- **Room database** on the phone: the medicine list, the answers, and the answers waiting to be sent.
- **The phone works out the doses** with the same rules as the backend: the dose ID, "due" for an hour, then "missed", "taken late" after an hour, answer from 2 hours early, undo within 10 minutes. A test checks that the phone makes the same dose ID as the backend.
- **Answers are saved on the phone first**, then sent. Without internet, WorkManager sends them as soon as the phone is online again, even if the app is closed. An answer the backend refuses is shown with the backend's reason, and the dose can be answered again.
- **One alarm at a time** with `AlarmManager`, for the next reminder. When it rings, the reminders due are shown and the next alarm is set. Everything is worked out again from the saved data each time, so answers given elsewhere, new prescriptions, restarts and time changes are handled.
- **Exact alarms** (`SCHEDULE_EXACT_ALARM`) when the patient allows them; otherwise a 10-minute window, the shortest Android allows without the permission. The app asks once, with a page that explains why.
- **Two reminders per dose:** at the dose time, and 30 minutes later if not answered. Answering from the reminder ("Taken" or "Skip") works without opening the app.
- **The locked screen shows only "Time for your medicine"**, never the medicine name.
- **Sign-out removes everything**: alarms, reminders on screen, background work and the saved data. When the sign-in ends by itself, answers that were not sent yet stay for the same patient (step [A8](../steps/a8-unsent-answers.md)).

## Why not `USE_EXACT_ALARM`

Android also has `USE_EXACT_ALARM`, which needs no permission from the patient. Google allows it only for alarm-clock and calendar apps, so a medicine app should not use it. `SCHEDULE_EXACT_ALARM` is allowed for apps whose main feature needs exact timing. Google Play asks for a declaration; this must be checked before release (approval A18).

## Consequences

- The phone's rules must stay the same as the backend's. If the backend changes them, the app must change too.
- The app sends the time the patient pressed the button, and the backend records it, up to 3 days later (since step [A8](../steps/a8-unsent-answers.md)). It comes from the phone's clock.
- Some phone makers delay alarms to save battery, even exact ones. On a Realme phone the alarms were given a window of up to about 17 minutes; in the test the reminders came at 20:01:47 and 20:30:13. See step [A2](../steps/a2-medicines.md).
- Server push (option 3) can be added later without changing this design.
