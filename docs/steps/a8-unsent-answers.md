# Step A8: Unsent answers stay, and keep their time

- **Date:** 16 December 2026
- **Status:** Built, and tested on a real phone with made-up patients.
- **Found in:** [A2](a2-medicines.md) (the time of an answer) and [A3](a3-readings.md) (unsent answers)

(Step A8 of the app is not the same as approval A8.)

## Why

1. **Unsent answers were lost.** A sign-in can end without the patient doing anything, for example after a password reset. The app then removed everything from the phone, also answers the hospital did not have yet.
2. **The hospital got the wrong time.** An answer given without internet was saved with the time it arrived. "Taken" at 20:05, sent at 22:30, looked like "taken late". After midnight it was refused.

## Decisions made with the user

| Question | Choice |
| --- | --- |
| How long do unsent readings stay after the sign-in ended? | 7 days. The backend refuses older typed readings. |
| How old may a medicine answer be when it arrives? | 3 days |

## What happens now

| When | What stays on the phone |
| --- | --- |
| The sign-in ends by itself | Only what is not sent yet. Medicine list, sent readings and reminders are removed. |
| The patient taps "Sign out" | Nothing, after the warning, as before |
| The same patient signs in again | Medicine answers and readings are sent. A started check-in is still there; the patient sends it. |
| Another patient signs in | Everything of the first patient is removed before the new sign-in is saved |
| Nobody signs in | Medicine answers go after 3 days, readings after 7 days, a check-in at the end of its day. Looked at once a day. |

While signed out, the app shows only: "Some answers are not sent yet. Sign in to send them." It does not say what they are.

## The time of a medicine answer

The app sends the time of the tap in the new, optional field `answered_at` of `POST /v1/medicines/doses`. The backend:

- saves that time in `effectiveDateTime`, and uses it for "taken late" and for the 10 minutes to undo
- accepts an answer on a later day, if the tap was on the day of the dose
- refuses a tap that was too early for the dose, or more than 3 days ago (`PATTACARE_DOSE_ANSWER_MAX_AGE_DAYS`)
- uses the time of arrival when the tap seems to be in the future. Then the phone's clock is wrong, and refusing a true "Taken" would be worse.

An app that does not send the time works as before.

## How it is built

- **The reason is saved on the phone.** The app remembers that the sign-in ended by itself, also after it was closed. Saved in one step with removing the sign-in.
- **The same patient** means the same hospital number, exactly. Capital and small letters count (decision [0011](../decisions/0011-hospital-numbers-matched-exactly.md)).
- **Sending twice is safe**, because the backend saves each dose and reading only once.
- **A reply that arrives after sign-out is not saved**, now also for medicines.

## Found and fixed on the way

- **An alarm stayed after the sign-in ended.** Found on the phone. The app stopped the reminders first and removed the medicine list afterwards. A refresh in between set the alarm again. Now the list goes first.
- **Refused answers** stayed in the phone's database for ever. Now they go after 3 days.

## Checks

| Check | Result |
| --- | --- |
| Backend: style, types and tests | 316 tests, all pass |
| App: code style and Lint (every warning is an error) | Pass |
| App: tests | 324 tests, all pass |
| The debug app builds | Pass |

**Breaking the code on purpose.** Thirty-one faults were added one at a time, in a separate copy. One was not caught at first. A test was added, and now all are caught.

## Testing on a real phone

On the user's phone (Realme, Android 13). Our backend ran on the computer with a pretend Medplum and two made-up patients. The hospital's server was not used for these tests.

| What was tried | Result |
| --- | --- |
| "Taken" without a connection at 07:22, sent at 07:26 | The record says 07:22 |
| The sign-in ended with a reading and a check-in answer not sent | The message is shown, also after closing and opening the app twice |
| The same patient signed in | The reading was sent with its own time. The check-in still had its answer. |
| The sign-in ended again with a reading not sent, and another patient signed in | Nothing of the first patient on any tab, and nothing was sent |
| The sign-in ended with nothing waiting | The usual message |
| Alarms after the sign-in ended, three times with the corrected app | None left |
| "Sign out" with an answer not sent | The warning was shown. After it nothing stayed, and nothing was sent. |
| The phone's log | No crash, and nothing private |

Not tried on the phone: an answer after midnight, and the removal after 3 and 7 days. These are checked by tests.

## Limits

- The time of the tap comes from the phone's clock. If the clock is behind, the saved time is too early.
- An answer for a medicine that was stopped before the answer arrives is refused, as before.
