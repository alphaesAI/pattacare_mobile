# Step A7: The daily check-in reminder

- **Date:** 15 and 16 December 2026
- **Status:** Built, and tested on a real phone with made-up questions.
- **Uses:** [A2](a2-medicines.md) and [A4](a4-checkin.md). No change in the backend.

(Step A7 of the app is not the same as approval A7.)

## Why

The check-in helps only when the patient does it. Until now, the app said nothing when one was waiting.

## Decisions made with the user

| Question | Choice |
| --- | --- |
| First reminder | 10:00 |
| Second reminder | 18:00, only if the check-in is not sent |
| Can the patient change the time? | Yes, the first one, in Profile: 7:00 to 15:00 |
| Can the patient turn it off? | Yes, in Profile. Medicine reminders stay on. |

## What the patient sees

| When | Reminder |
| --- | --- |
| First one | "Your check-in for today is ready" |
| Second one | "Your check-in is still waiting" |
| Answers are on the phone, but not sent | "Your check-in is not sent yet" |
| The app cannot find out if there is a check-in | "Time for your daily check-in", but only when there was one the day before |
| The phone is locked | "You have a reminder. Unlock to see it." Nothing about health. This follows the phone's own setting for private notifications. |

A tap opens the first open question. There is no reminder when the check-in is sent, when the hospital has none that day, or when the app cannot show it.

After sending a check-in, a patient whose phone does not allow notifications yet is asked once: "Remind you tomorrow?"

## What was built

| Part | What it does |
| --- | --- |
| `:core:reminders` | The rules, the alarm and the notification. The alarm code is now shared with the medicine reminders. |
| `:app` | The card in Profile. A tapped reminder opens its tab, once. |
| `:feature:checkin` | The question after the check-in |

## How it is built

- **The phone's own alarm**, as for medicines (decision [0010](../decisions/0010-medicines-work-offline-and-reminders-run-on-the-phone.md)). No push messages and no server change.
- **The app asks the backend only when the alarm rings**, and waits at most 6 seconds. The next alarm is set before that, so a problem never stops later reminders.
- **No late surprise.** Signing in, turning the reminder on or changing the time does not bring a reminder for a time that is already over. A phone that was off all day does not remind after 22:00.
- **The reminder goes away** when the check-in is sent, and at midnight.
- **Sign-out** removes the alarm, the reminder and the patient's choice. The next patient on the phone starts with the usual time.

## A fault found and fixed on the way

A tapped medicine reminder could open the Medicines tab again when the phone was turned, or when the app was opened from the recent apps. Now a tap counts once.

## Checks

| Check | Result |
| --- | --- |
| App: code style and Lint (every warning is an error) | Pass |
| App: tests | 303 tests, all pass |
| The debug app builds | Pass |

**Breaking the code on purpose.** Twenty-two faults were added one at a time, and all were caught. One run was stopped half way and left a fault in the code. It was found and removed, and those faults were tried again in a separate copy.

## Testing on a real phone

On the user's phone (Realme, Android 13), signed in as the test patient on the real Medplum server. The questions and the main system were made up, on the computer. The reminder times were set to a few minutes ahead, in test versions that are not kept. Nothing was written to the server.

| What was tried | Result |
| --- | --- |
| The card in Profile, and choosing a time | As designed |
| First reminder, set for 00:17 | Came at 00:17, with the right words |
| A tap on it | Opened question 1, and the reminder went away |
| One question answered, then the app left | Second reminder, set for 00:23: "Your check-in is not sent yet". It came at 00:25. |
| A tap on it | Opened question 2 |
| The check-in sent, then "Yes, remind me" | "Reminder is on". The test version always showed this question, because the phone already allows notifications. |
| The app stopped, and the first time of the next test came | The alarm woke the app. No reminder, because the check-in was sent. |
| The same, with a check-in waiting | Second reminder, set for 00:43: "Your check-in is still waiting". It came at 00:44, and a tap opened question 1. |
| Turning the reminder off, and closing and opening the app | The alarm is gone, and the reminder stays off. Turning it on sets the alarm again. |
| The phone's log | No crash, and nothing about health |

Some phones give alarms a window of some minutes to save battery. On this phone it was about 4 minutes.

Not tried on the phone: the locked screen, a phone that does not allow notifications, no internet, and a restart of the phone. All but the restart are checked by tests.

## Not done yet

- Real check-ins (approval A12, on hold). Until then, real patients get no check-in reminder.
