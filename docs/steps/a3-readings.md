# Step A3: Readings screen

- **Date:** 15 December 2026
- **Status:** Done; tested on a real phone with the real Medplum server
- **Backend part:** [B5](b5-device-readings.md) and [B5, part 2](b5-on-the-real-medplum.md)

## Why

After surgery, patients measure blood pressure, oxygen, pulse and weight at home. This step gives them a place to save the numbers, also without internet.

## Decisions made with the user

| Question | Choice |
| --- | --- |
| Look | The approved design with eight screens, made before the code |
| No internet | The reading is saved on the phone and sent later, marked "Saved, will be sent" |
| The usual ranges | They stay in the backend, in one place. The phone keeps a copy, so the message also appears without internet. |
| A "Call the hospital" button | Not now: the hospital's phone number (approval A16) is on hold |
| The ranges and the message | A draft until a doctor confirms them (approval A10) |

## What was built

| Part | What it does |
| --- | --- |
| Backend | `GET /v1/readings/rules`: the limits, the usual ranges, the message and how old a reading may be. Each reading now also says until when it can be deleted, and a pulse says which reading it was taken with. |
| `:core:model` | The reading, the rules, the typing-mistake check and "latest of each kind" |
| `:core:network` | The four reading calls |
| `:core:database` | Five new tables. The database is now version 2; Room makes the change from version 1. |
| `:core:data` | The reading repository: saves on the phone first, then sends; refreshes; deletes |
| `:core:reminders` | Sends waiting readings in the background when there is internet, and stops at sign-out |
| `:feature:readings` (new module) | The screens |
| `:core:designsystem` | Six line icons, an amber notice, and one shared status label used by Medicines too |
| `:app` | The Readings tab. The bottom bar is hidden while typing, so a tap on it cannot lose a half-typed reading. |

## The screens

1. **Readings**: the latest blood pressure, oxygen, pulse and weight, "All my readings", and "Add a reading".
2. **What did you measure?**: the four kinds, with a short explanation.
3. **The form**: large number fields, and the time ("Today, 18:40") with "Change" for a reading taken earlier.
4. **A typing mistake**: "Oxygen must be between 50 and 100. Check the number and type it again."
5. **Reading saved**: the value, and the calm message only when it is outside the usual range.
6. **All my readings**: the last 90 days, by day. "Hospital" marks readings taken there. "Delete" is shown for 10 minutes and asks first.
7. **No internet**: a note, and "Saved, will be sent" on each waiting reading.
8. **No readings yet**: what can be saved here. Shown only after the list was really fetched.

The start of the tab always says: "Nobody is alerted when you save a reading. If you feel unwell, call the hospital." This is true while approval A11 is on hold.

## How it is built

- **Saved first, then sent.** Each reading gets a one-time ID on the phone, so sending it twice saves it once, also when the answer was lost on the way.
- **A slow connection does not keep the patient waiting**: after 8 seconds the reading counts as "will be sent".
- **Refused later**: if the backend refuses a waiting reading, it stays in the list as "Not saved" with the reason, and a red note on the Readings tab points to it. It is never shown as the latest reading.
- **The backend stays the judge.** The phone checks with the saved rules; the backend checks again.
- **A list that is already old is not used**: if a reading was sent or deleted while the list was being fetched, the list is fetched again.
- **Sign-out removes everything**, also when an answer arrives afterwards.
- **Very large text**: cards and fields go below each other.

## Added afterwards: a warning at sign-out

Signing out removes everything from the phone, also readings and medicine answers that were not sent yet. When something is still waiting, the sign-out question now also says: "Some readings or answers are not sent yet. They will be lost if you sign out now." When nothing is waiting, the question is as before. Tested on the real phone, both ways.

## Checks

| Check | Result |
| --- | --- |
| Backend: style, types and tests | 299 tests, all pass |
| App: code style and Lint (every warning is an error) | Pass |
| App: tests, including the change from database version 1 to 2 | 185 tests, all pass |
| The debug app builds | Pass |
| The screens drawn on the computer and compared with the design, also dark and with very large text | Match. The choice sheet and the time dialog could not be drawn this way; they were checked on the phone. |

**Breaking the code on purpose.** Seven faults were added one at a time, and the tests failed each time: no internet treated as a refusal; sign-out keeping the readings; an old list replacing newer readings; the pulse left out of the range check; "Delete" always shown; a refused reading shown as the latest; a typing mistake saved.

## Testing on a real phone

On the user's phone (Realme, Android 13), signed in as the test patient, with the backend on the computer and the real Medplum server.

| What was tried | Result |
| --- | --- |
| Install over the older version | Works. The app still opened, with its older database changed to version 2. |
| The old sign-in was no longer valid | The app asked to sign in again, then worked |
| Blood pressure 165/95 with pulse 78 | Saved, with the calm message |
| Oxygen 970 | "Oxygen must be between 50 and 100." Nothing was sent. |
| Weight 70.5 for yesterday, with the connection cut | "Saved, will be sent" |
| Connection back, app in the background | Sent by itself after about 80 seconds |
| Oxygen 97 with pulse 72, app closed and opened again | Read back from the server as one reading with its pulse |
| Delete | Asks first, then the reading is gone |
| The backend's log | No measured values in it |

All test readings were deleted. The server keeps them marked "entered in error".

## Problems found during the step

- **The empty Readings page showed the Medicines text** ("No medicines yet") on the phone. Two modules used the same name for a text, and Android keeps only one of them when it builds the app. Tests of one module cannot see this. Sign-in and Medicines shared such names too. Now each module's texts start with the module's name, and Lint refuses any other name.
- **The time dialog was too tall**: the keyboard covered "Cancel". The days are now short ("Sun 13").

- **A normal blood pressure with an unusual pulse got no message.** The backend looked only at the blood pressure. Now the pulse counts too.
- **The green status text** ("Taken 08:10") was just under the readable contrast (4.49 instead of 4.5). It is slightly darker now, and a test checks all status colours.
- **With very large text** the two blood pressure fields were not in line. They now go below each other.

## Not done yet

- **When the sign-in ends by itself** (for example after a password reset), readings and answers that were not sent yet are removed without a warning. To be decided with the user.
- **A doctor confirms** the ranges, the message and the line "Nobody is alerted" (approval A10).
- **Alerts for very high or low readings** (approval A11) and the "Call the hospital" button (approval A16) are on hold.
- **Reading from devices** through Health Connect is a later step.
