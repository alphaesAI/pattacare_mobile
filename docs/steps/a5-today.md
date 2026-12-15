# Step A5: Today tab

- **Date:** 15 December 2026
- **Status:** Built, and tested on a real phone with made-up medicines and questions.
- **Uses:** [A2](a2-medicines.md), [A3](a3-readings.md) and [A4](a4-checkin.md). No change in the backend.

(Step A5 of the app is not the same as approval A5.)

## Why

The app opens on the Today tab. Until now it was empty. A patient should see at once what there is to do today, without looking through the other tabs.

## The screen

The design was approved by the user before the build. It has the same look as the check-in: the teal top, large cards, and the road of recovery that joins them. A red ring means "to do now", and a tick means "done".

1. **Top**: the greeting, the date, the day after surgery, and for example "2 things to do now."
2. **Medicine**: the dose due now, with Taken and Skip. When nothing is due: the next dose. A missed dose can still be recorded the same day.
3. **Check-in**: start, continue, or done for today. If it cannot be started, the card says why.
4. **Latest readings**: blood pressure, oxygen, pulse and weight, with "Add a reading".
5. **Bottom**: "If you feel very unwell, do not wait. Call the hospital."

## What was built

| Part | What it does |
| --- | --- |
| `:feature:today` (new module) | The screen and its rules |
| `:core:ui` (new module) | Screen parts that several tabs use: the teal top, the "Skip" sheet, the messages after an answer, and the cards with the latest readings. They were moved out of the other tabs. The only change there: on a small phone, the reading cards now also fit in the Readings tab. |
| `:core:data` | The Today tab can follow the check-in saved on the phone |
| `:feature:checkin`, `:feature:readings`, `:app` | "Start check-in" opens the first question directly, "Continue" the first open one, and "Add a reading" the choice of what was measured |

## How it is built

- **It never says "all done" by guessing.** While the check-in or the medicine list is not known, that line is left out. "No medicines yet" is only said when the list was really fetched.
- **The dose due now comes first**, then the latest missed one. The others are counted, with a link to the Medicines tab.
- **Fast taps are safe.** After "Taken", the next medicine takes the same place on the screen. The buttons wait a moment after each tap, so a second tap cannot answer the next medicine or send the first answer twice.
- **Numbers never break.** The page looks at the real space and the text size, and puts the cards below each other when a number would not fit.
- **Readings are shown without a judgement**, because the usual ranges are not confirmed by a doctor yet (approval A10).
- **It works without internet** with what is saved on the phone. At midnight, the new day is fetched.

## Checks

| Check | Result |
| --- | --- |
| App: code style and Lint (every warning is an error) | Pass |
| App: tests | 263 tests, all pass |
| The debug app builds | Pass |
| Screens drawn on the computer in light, dark, on small phones and with very large text, and compared with the design | Match after the fixes below |

**Breaking the code on purpose.** Ten faults were added one at a time. Seven were caught. Three were not: the order of two doses due now, yesterday's check-in shown after midnight, and a button that starts its action again. A test was added for each, and now all ten are caught.

## Testing on a real phone

On the user's phone (Realme, Android 13), signed in as the test patient on the real Medplum server. The medicines, the questions and the main system were made up, on the computer. Nothing was written to the server.

| What was tried | Result |
| --- | --- |
| Two medicines due, one missed, one later, and the check-in open | "4 things to do now." |
| Three very fast taps on "Taken" | One answer saved, after the fix below. The next medicine was not answered. |
| Undo | The dose is asked for again |
| Skip with the reason "Felt unwell" | Saved with the reason, and shown in the Medicines tab |
| The missed dose | Recorded. Then the next dose is shown. |
| "Start check-in", stopping after one question, "Continue check-in" | Goes on with question 2 |
| "Add a reading" | Opens the choice. Opening the Readings tab itself does not. |
| The app closed, and opened with the connection cut | The medicines and the check-in were still there, with "No internet" |
| Online again, and the check-in sent | Saved once. Then "All done for now." |
| The phone's log | No medicine names or answers |

Not tried on the phone: saving a new reading from this tab, and midnight. Both are checked by tests.

## Problems found during the step

- **A blood pressure of 165/95 broke into "165/9" and "5"** on a small phone, and "mmHg" into single letters. Now checked by tests with real letter widths.
- **Fast taps sent the same answer twice** (found on the phone). Fixed as described above.
- **"1 of 8 answered" did not match "Question 2 of 9"** in the check-in, which also counts the medicine list (found on the phone). Today now says "1 answer saved".
- **The app closes when the backend sends a reply it cannot read** (found on the phone, because the stand-in sent a wrong one). The real backend does not send such a reply, and the fault is older than this step. Not fixed yet.

## Not done yet

- The app must not close because of a reply it cannot read.
- The daily check-in reminder.
- Test medicines on the real server (approval A6) and the real check-in (approval A12).
