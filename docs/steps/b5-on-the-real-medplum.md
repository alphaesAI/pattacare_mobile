# Step B5, part 2: readings access on the real Medplum server

- **Date:** 15 December 2026
- **Status:** A9 done on the server. The Readings screen was built in step [A3](a3-readings.md).
- **Approvals:** A9 and A5 in [approvals.md](../approvals.md)
- **Before this:** [B5, device readings](b5-device-readings.md) (built against the stand-in) and [B4, part 2](b4-on-the-real-medplum.md) (medicines access)

## Why

Patients need to save their own blood pressure, oxygen, pulse and weight readings, and see them again. Until now, the access rule refused all readings.

## The access rule

The rule has two parts for readings, because a patient's record can also hold readings the **hospital** took:

| Vital signs | The patient may |
| --- | --- |
| All their own, including the hospital's (`subject` is the patient) | Read and search |
| Only those they recorded themselves (`performer` is also the patient) | Create and update |
| Any | Not delete |

- **Vital signs only.** Other observations about the patient, such as check-in answers and scores, stay hidden.
- **A wrong entry is marked as entered in error,** not deleted, so nothing is lost.

## A gap in the A5 rule, found and fixed

Writing this rule showed that the first A5 rule was too wide. It let a patient change **any** dose record about themselves, including one the hospital recorded. The A5 checks did not test that case. The app never does it, and the server held no dose records when the fix was made.

The rule for dose answers now has the same two parts: read all their own, but create and change only those they recorded themselves. The [A5 page](b4-on-the-real-medplum.md) is corrected.

**Lesson:** an access check must also try records about the same patient that **someone else** made, not only other patients' records.

## How we worked

1. **Read-only check:** does the main PattaCare system react to new readings? It sends no WhatsApp messages or alerts for them. They can appear in the summary note a doctor opens, without a "patient reported" label; that label is part of A11, which is on hold.
2. **Practice copy:** the new rule and 27 access checks. One failed at first, and that was the A5 gap. After the fix, all passed, and so did recording and undoing an own dose. The mobile backend was also run against the practice copy: saving blood pressure, oxygen, pulse and weight, sending the same readings again (no duplicates), listing, and deleting a wrong entry all worked.
3. **The server:** a dry run first, then the change, then the checks with the test patient's own sign-in.

## Checks on the server

| Check, as the test patient | Result |
| --- | --- |
| Save own reading; mark it as entered in error | Allowed |
| Save a reading for another patient | Refused |
| Save a reading that looks like the hospital's | Refused |
| Save a record that is not a vital sign | Refused |
| Search readings | Own and the hospital's vital signs about the patient; nothing else |
| Read another patient's reading | Refused |
| Move own reading to another patient, or change its category | Refused |
| Change the hospital's reading, also when claiming it as own | Refused |
| Take over another patient's reading | Refused |
| Delete own or the hospital's reading | Refused |
| Record and undo own dose | Allowed |
| Read a dose the hospital recorded | Allowed |
| Change a dose the hospital recorded, also when claiming it as own | Refused |
| Record a dose for another patient; delete own dose | Refused |
| Read another patient's record; change own Patient record | Refused |

All 29 checks passed. The 7 test records were deleted afterwards, and the numbers of readings and dose records were the same as before.

## To solve before real use: the sign-in limit

Medplum limits password sign-ins per network address. On the practice copy, with its default settings, the limit was **5 per minute**. All patients sign in through the mobile backend, so Medplum sees one address, and they would share the limit. The next person gets "The service is busy. Please try again in a few minutes."

This is fine for testing. It must be solved before many patients use the app, in the step that runs the backend on a server. The backend also does not log why it gave this answer; that should be added.

## What is next

- **A10:** the high/low ranges and the message for a reading outside them.
- **The Readings screen** in the app: built afterwards, in step [A3](a3-readings.md).
