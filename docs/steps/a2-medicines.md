# Step A2: Medicines screen and reminders

- **Date:** 13 to 14 December 2026
- **Status:** Done against the stand-in Medplum; tested on a real phone
- **Decision:** [0010](../decisions/0010-medicines-work-offline-and-reminders-run-on-the-phone.md)

## Why

Taking medicines on time is the first thing patients need after surgery, and the first feature of the app. The backend part was built in step [B4](b4-medicines.md). This step adds the screen, the reminders, and answering without internet.

## Decisions made with the user

| Question | Choice |
| --- | --- |
| What a locked phone shows | Only "Time for your medicine". The medicine name shows after unlocking. |
| A second reminder | One, 30 minutes after the dose time, if the dose is not answered |
| No internet | Answers are saved on the phone and sent later. The patient sees "Saved, will be sent". |
| Exact times | The app asks for "Alarms & reminders" once, with a page that explains why. Without it, reminders may be up to 10 minutes late. |
| Look | The approved preview: today's doses grouped as Morning, Afternoon and Night, a summary at the top, Taken and Skip on each dose |

## What was built

| Part | What it does |
| --- | --- |
| `:core:model` | Medicine, dose, answer and the dose rules, the same as the backend's |
| `:core:network` | The four medicine calls of the backend |
| `:core:database` (new module) | A Room database: the medicine list, answers, and answers waiting to be sent. Its schema is saved in the repository, so later changes can be checked. |
| `:core:data` | The medicine repository: refreshes, answers (saved first, then sent), undo, and today's doses worked out on the phone |
| `:core:reminders` (new module) | The alarm, the reminders with "Taken" and "Skip", the background sender, the daily refresh, and the start and stop at sign-in and sign-out |
| `:feature:medicines` (new module) | The Medicines screen, the Skip sheet, "All my medicines", the reminder questions, and the "Reminders on time" page |
| `:app` | The Medicines tab, opening it from a reminder, and WorkManager started with Hilt |
| `:core:designsystem` | Six new line icons (bell, bell off, sun, moon, clock, cloud), and the colours of the message bar at the bottom |

![The Medicines screen on a real phone](images/a2-screens.png)

The pictures were taken on a Realme phone (Android 13) with test medicines from the stand-in Medplum. The phone's status bar was cut off, and the reminder picture shows only the Pattacare reminder. The lavender "Undo" in the third picture was fixed afterwards (see "Problems found").

## Made easy to use

- **Today in one look**: "1 of 6 doses taken today" and the next dose time at the top.
- **Grouped by time of day**: Morning, Afternoon and Night, each dose with its time on the right.
- **Status in words and colour**: Coming up, Due now, Taken, Taken late, Skipped (with the reason), Missed. Never colour alone.
- **The dose due now stands out** with a coloured border and a filled "Taken" button.
- **A missed dose can still be recorded** the same day, with a short note that says so.
- **Undo** for 10 minutes, from the message bar or the dose.
- **Skip asks why**, but the reason is optional.
- **Without internet** nothing is lost: the dose shows "Saved, will be sent", and a note at the top says the answers will be sent when the phone is online.
- **Pull down to refresh.** The list also refreshes when the app opens.
- **"All my medicines"** lists every prescription with its times and end date, and "When needed" medicines, which have no reminders.
- **Reminders can be answered** with "Taken" or "Skip" without opening the app. Tapping the reminder opens the Medicines tab.
- **If reminders are off**, a red note says so, with a "Turn on" button that opens the phone's settings.

## Security and privacy

| Measure | Why |
| --- | --- |
| The locked screen shows only "Time for your medicine" | Others who see the phone do not learn what the patient takes |
| Sign-out removes the alarm, the reminders on screen, the background work and the saved medicines | The next person using the phone sees nothing |
| The reminder buttons and alarms work only inside the app (`exported=false`, immutable `PendingIntent`s) | Other apps cannot answer doses for the patient |
| The restart and time-change receiver accepts only the system events it is for | Found by Lint: other apps cannot make it run |
| The saved data is in the app's private storage, and app backups are off (step A0) | |

## How it is built

- Google's recommended architecture, as before: screen → view model → repository → database and network.
- **Offline first**: the screen shows what is saved on the phone; the network only updates it.
- **The phone works out the doses** from the saved list with the backend's rules. A test checks that the phone makes the same dose ID as the backend's own example.
- **Answers**: saved as "waiting" first, then sent. Without internet, or when the backend is busy, they stay and WorkManager sends them when the phone is online. If the backend refuses, the dose shows "Not saved" with the backend's reason, and can be answered again.
- **Reminders**: one alarm at a time. When it rings, the reminders due are shown, answered ones are removed, and the next alarm is set. It is set again after a restart, an app update, a time or time-zone change, and when the exact-alarm permission changes.
- **The test backend address** for debug builds can now be changed when building (`-Ppattacare.debugApiBaseUrl=http://localhost:8010/`), for testing on a real phone over a USB cable. Only the emulator's address and `localhost` are accepted.

## Checks

| Check | Result |
| --- | --- |
| Code style and Android Lint (every warning is an error) on all nine modules | Pass |
| Tests: dose rules, the database, the repository (answers, no internet, refusals, undo, refresh), the reminder plan, the reminders and alarms, start and stop at sign-in and sign-out, the view model, the screens, colour contrast | 130 tests, all pass |
| The debug app builds | Pass |

**Breaking the code on purpose.** Five faults were added one at a time, and the tests failed each time:

1. A reminder for a dose already answered.
2. The medicine name shown on the locked screen.
3. No internet treated as a refusal (the answer would be lost).
4. Sign-out keeping the saved medicines.
5. "Missed" after 90 minutes instead of 60.

## Testing on a real phone

The emulator used too much of the computer's memory, so the user connected their own phone (Realme, Android 13) by USB. The test backend ran on the computer with the stand-in Medplum and test medicines only. The phone reached it through the cable (`adb reverse`). Nothing else on the phone was changed.

| What was tried | Result |
| --- | --- |
| Set up the app with a test patient, open Medicines | Works. Shows the doses of the day, grouped, with the right statuses. |
| "Turn on reminders" | Android's own question appears; after "Allow" the reminder card goes away. Android 13 allows exact alarms by default, so the "Reminders on time" page is correctly not shown. |
| Taken, then Undo | Works. "Taken late 19:53", then back to "Missed". |
| Skip with "Ran out" | Works. "Skipped · Ran out". |
| Taken with the backend cut off | "Saved, will be sent" and "Saved on this phone. It will be sent when you are online." |
| Backend connected again, app in the background | Sent by itself within about 15 seconds |
| The reminder at 20:00 | Came at 20:01:47, one for each medicine, with "Taken" and "Skip". Marked private, with the locked-screen version. |
| "Taken" from the reminder | Works without opening the app. The reminder goes away; the app shows "Taken 20:06". |
| Tapping a reminder | Opens the app. The reminder closes; the dose is still waiting for an answer, so the second reminder stays planned. |
| The second reminder at 20:30 | Came at 20:30:13: "Reminder: Amoxicillin 500 mg. Not answered yet. Did you take it?" |

## Problems found during the step

- **Some phones may delay reminders.** Android recorded the alarms as exact, but the phone gave them a window to save battery: about 5 minutes for 20:00 and about 17 minutes for 20:30. In the test, the reminders came at 20:01:47 and 20:30:13. Several phone makers do this, and it can be worse when the phone is unused for hours. To be watched in longer tests (see "Not done yet").
- **The message bar's "Undo" was lavender**, Material's default, on the real phone. The theme now sets the message bar colours in light and dark, with contrast tests.
- **Lint found** that the restart receiver did not check which event it received, and that an Android 12 constant was used on older phones. Both fixed.
- **A test of the view model** first failed because the screen state is only worked out while something watches it, as the screen does. The tests now watch it too.

## Not done yet

- **Late reminders on some phones**: if longer tests show late reminders, the user decides between asking the patient once to turn off battery saving for Pattacare, and using Android's alarm-clock alarm, which phones do not delay but which shows an alarm icon in the status bar.
- **The time of an answer sent later**: the backend records when an answer arrives, not when the patient pressed the button. An answer sent later shows a later time, and one sent after midnight is refused. A small backend change is needed: accept the time the patient answered, within limits.
- **"Saved, will be sent"** does not say whether the dose was taken or skipped. To be improved with the user.
- **The Today tab** does not show doses yet.
- **The Google Play declaration** for exact alarms (approval A18), and no WhatsApp reminders for app users (approval A8).
- **Real Medplum** waits for approvals A1 to A6.
