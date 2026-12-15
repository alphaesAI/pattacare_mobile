# Step A6: Replies the app cannot read

- **Date:** 15 December 2026
- **Status:** Built, and tested on a real phone.
- **Found in:** [A5](a5-today.md)

(Step A6 of the app is not the same as approval A6.)

## Why

When the backend sent a reply that the app could not read, the app closed. Our backend does not send such replies, but a fault in it, or another system between the phone and the backend, could. A patient must not lose the app because of that.

## What was built

| Part | What it does |
| --- | --- |
| `:core:network` | One place that all calls go through. A reply that cannot be read becomes one known error, `UnreadableReplyException`. |
| `:core:data` | Each repository says what that error means for the patient |

## What the patient sees

| Where | With a reply that cannot be read |
| --- | --- |
| Sign-in and setup | "Something did not work", not "no internet" |
| Already signed in | Stays signed in |
| Medicines and readings | What is saved on the phone stays, with a notice that there is a problem |
| A medicine answer or a new reading | Kept on the phone and sent again later |
| Undo | The app looks at the hospital's list. It says "undone" only when the answer is really gone there. |
| Check-in | What is saved on the phone, or "Something did not work". Never "received". |

## How it is built

- **Safe also where nobody thought of it.** The new error is a kind of network error, and all code that makes calls already handles those.
- **The error does not contain the reply.** The original error quotes a part of the reply, which can hold health data or tokens. It could end up in a crash report.
- **Sending again is safe**, because the backend saves each answer, reading and check-in only once.

## Related faults found and fixed

- A success reply without a body marked a medicine answer as "could not be saved". Now the answer is kept and sent again.
- A reading counted as saved when the reply had a status the app does not know. Now it is kept and sent again.
- Two medicines with the same ID in one list closed the app. Now the saved list stays, with a notice.
- Reading rules that could not be read would have stopped the readings. Now the readings go on.

## Checks

| Check | Result |
| --- | --- |
| The new tests with the old code | 13 of 14 failed, so they show the fault |
| App: code style and Lint (every warning is an error) | Pass |
| App: tests | 278 tests, all pass |
| The debug app builds | Pass |

The tests use seven kinds of bad replies: not JSON, cut off, the wrong shape, missing parts, "null", empty, and no body.

**Breaking the code on purpose.** Twelve faults were added one at a time. All twelve were caught.

## Testing on a real phone

On the user's phone (Realme, Android 13), signed in as the test patient. A small program on the computer answered every call with a reply the app cannot read. Nothing reached the real server.

| What was tried | Result |
| --- | --- |
| Opening the app, and all five tabs | The app stayed open, and the patient stayed signed in. Today, Medicines and Readings say that they "could not be updated". The check-in stayed "Done for today". |
| Connection, in Profile | "Not connected" |
| Saving a made-up weight | "Saved, will be sent" |
| Closing and opening the app | The weight was still there, and the app tried to send it again |
| Deleting it | Gone, and not sent again |
| The phone's log | No crash, and no text from the replies |

Not tried on the phone: signing in, a medicine answer, undo, and sending a check-in. These are checked by tests with the real network code.
