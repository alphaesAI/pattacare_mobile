# Step A4: Check-in screens, part 1

- **Date:** 15 December 2026
- **Status:** Built, and tested on a real phone with made-up questions. Real use waits for the check-in API in the main PattaCare system (approval A12, on hold).
- **Backend part:** [B6](b6-daily-checkin.md)

## Why

After surgery, the patient answers a few questions each day. This step gives the questions their screens on the phone.

## Decisions made with the user

| Question | Choice |
| --- | --- |
| Look | The first design was plain and the user did not like it. It was drawn again from the user's earlier A2UI designs, with exactly the screens they chose. |
| A2UI | The backend sends the questions as one A2UI 1.0 message. The app draws each card itself. |
| Part 1 (this step) | Good morning, pain with the face, yes or no, temperature, pulse, drain colour, own words, the medicine checklist, "Is everything correct?", and the simple screens |
| Part 2 (later) | The body pain map and the wound photo. Both need decisions from the hospital first. |

## The screens

1. **Good morning**: the greeting, the day after surgery on a road of recovery, and "If you feel very unwell, do not wait for the check-in. Call the hospital." Without a known surgery day, the road is not shown. The day is never guessed.
2. **Pain**: the numbers 0 to 10 around a face that changes with the number, and the words "No pain" to "Worst pain".
3. **Yes or no**: two large cards and "I'm not sure".
4. **Drain colour**: four drain bags, each with its name, and "I'm not sure".
5. **Temperature**: a thermometer, °C or °F, buttons, a slider, or typing. "I don't have a thermometer" counts as not sure.
6. **Pulse**: buttons or typing.
7. **Own words**: optional, up to 300 characters.
8. **Medicines**: each dose whose time has come, with Taken, Skipped or No stock.
9. **Is everything correct?**: all answers; a tap changes one.
10. **Thank you**, **Done for today**, **No internet**, **Sending did not work**, **no check-in today**, and **today's check-in is not in the app**.

## What was built

| Part | What it does |
| --- | --- |
| Backend | Three additions to the A2UI message: the `DrainPicker` card, the `MedicineChecklist` card, and a short label for each question. `surgery_day` in today's answer, when the main system sends it. |
| `:core:model` | The questions, the answers, and the check that an answer fits its question |
| `:core:network` | The two check-in calls |
| `:core:database` | One table with one row: today's check-in. The database is now version 3. |
| `:core:data` | The strict A2UI reader and the check-in repository |
| `:core:reminders` | Sign-out also removes the check-in |
| `:feature:checkin` (new module) | The screens |
| `:app` | The Check-in tab. The sign-out warning now also counts a check-in that was not sent. |

## How it is built

- **The A2UI message is read strictly.** An unknown card, a missing part, or a card that is not in the list of steps means the whole check-in is not shown, and the patient is asked to call the hospital. A question is never left out or guessed.
- **Both sides are tested with the same message.** The app's tests read a file that the backend's tests compare with what the backend really sends.
- **Every answer is kept on the phone straight away**, so closing the app loses nothing. Saving an answer never waits for the internet.
- **Nothing is filled in for the patient.** The temperature and pulse are empty until the patient types or taps a button.
- **Sending twice saves once.** The phone makes one ID for the check-in and uses it again after a failed try, also when the app was closed in between.
- **"Received" is shown only when the backend says so.** Otherwise the patient reads that the hospital may not have received it.
- **Answers belong to one day.** After midnight at the hospital, yesterday's answers are removed the next time the app looks at them, and never sent as today's.
- **After sending, the answers are removed from the phone.** Only "done today" stays.
- **If the hospital changes the questions** in between, the answers that still fit are kept, and the patient goes on from the first new question.
- **The medicine answers** are saved as in the Medicines tab when the patient goes on, so a dose marked Taken gives no reminder any more. A dose the hospital already has is shown but cannot be changed here. They are not part of the check-in that is sent.
- **A fast double tap** cannot answer the next question by mistake.

## Checks

| Check | Result |
| --- | --- |
| Backend: style, types and tests | 309 tests, all pass |
| App: code style and Lint (every warning is an error) | Pass |
| App: tests, including the change from database version 1 and 2 to 3 | 226 tests, all pass |
| The debug app builds | Pass |
| 18 screens drawn on the computer in light, dark and with very large text, and compared with the design | Match after the fixes below |
| A whole check-in over the API, signed in on the real Medplum as the test patient, with a stand-in for the main system | A failed save says "not saved"; sending again saves it once; then "done" |

**Breaking the code on purpose.** Eleven faults were added one at a time. Nine were caught. Two were not: a new ID for each try, and a tap on the question that is fading out. A test was added for each, and now all eleven are caught.

## Testing on a real phone

On the user's phone (Realme, Android 13), signed in as the test patient on the real Medplum server. The questions, the medicines and the main system were made up, on the computer. No check-in and no medicine answer was written to the server.

| What was tried | Result |
| --- | --- |
| Install over the older version | Works. The patient was still signed in, with the database changed to version 3. |
| "Next" without an answer | "Please choose an answer first." |
| The app installed again in the middle of the questions | Went on at the first open question, with all earlier answers |
| Temperature 372 | "Please check the number. It must be between 30 and 45 °C." |
| Medicines: one Taken, one No stock | Sent, and shown in the Medicines tab as "Taken late" and "Skipped · Ran out" |
| Pain changed from 7 to 4 in the list of answers | Back to the list, with the new answer |
| Sending with the connection cut | "Sending did not work". After closing and opening the app, every answer was still there. |
| Sending when the main system cannot save | "Sending did not work". Nothing was saved. |
| Signing out with the check-in not sent | The warning was shown |
| Sending again | Saved once, with the right answers. Then "Thank you" and "Done for today". |
| After sending | The answers are gone from the phone's database. They are not in the backend's log or the phone's log. |

## Problems found during the step

- **With very large text on a small phone, parts were cut off**: the "Start check-in" button, "I'm not sure" under the drain bags, and the second medicine. The pages now scroll instead, and a test checks it.
- **With a slow connection, saved answers could be hidden** behind "No internet". Now the app waits at most 8 seconds and then shows what is on the phone.
- **The medicine checklist was missing** (found on the phone) when the Medicines tab had not been opened, because only that tab and a background job fetched the list. The Check-in tab now fetches it too. Slow medicines do not hold up the questions.
- **"+" turned the typing mistake 372 into 45.0** (found on the phone), a number the patient never meant. From a wrong number, the buttons now start at the ordinary value.
- **The greeting had no name** (found on the phone) when the app was opened without internet. The name is now fetched again later.

## Not done yet

- **The real questions**: the check-in API in the main PattaCare system (approval A12).
- **Part 2**: the body pain map (a doctor decides the places and how they are scored) and the wound photo (the patient's consent, safe storage, and a person who looks at the photos).
- **The daily check-in reminder.**
- **What the app shows after a high-risk check-in** (approval A14, words from a doctor).
