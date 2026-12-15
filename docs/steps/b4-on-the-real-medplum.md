# Step B4, part 2: medicines access on the real Medplum server

- **Date:** 15 December 2026
- **Status:** A5 done, and its rule was made stricter later the same day (see "Corrected" below). A6 (test prescriptions) is waiting for management; see below.
- **Approvals:** A5 and A6 in [approvals.md](../approvals.md)
- **Before this:** [B4, medicines](b4-medicines.md) (built against the stand-in) and [B3, part 2](b3-on-the-real-medplum.md) (sign-in on the real server)

## Why

The patient access rule from A3 only let a patient read their own Patient record. The Medicines screen also needs to read the patient's prescriptions and save each dose answer (taken, skipped, undo). A5 adds exactly that, and nothing more.

## The access rule now

| Record | The patient may | Limited to |
| --- | --- | --- |
| Patient | Read | Their own record |
| MedicationRequest (prescriptions) | Read and search | Their own (`subject` is the signed-in patient) |
| Medication (medicine details) | Read and search | Medicine details hold no patient data |
| MedicationAdministration (dose answers) | Read and search | Their own (`subject` is the signed-in patient) |
| MedicationAdministration (dose answers) | **Create and update; not delete** | Their own, and only those they recorded themselves (`performer` is the signed-in patient) |

Everything else is refused. Two choices worth noting:

- **No delete for dose answers.** "Undo" marks a dose answer as entered in error instead of deleting it, so the care team can always see what happened. Medplum's `interaction` setting allows create and update without delete.
- **Writes are checked too.** Medplum checks a new or changed record against the same rule, so a patient cannot record a dose for someone else, or move their own dose answer to another patient.

**Corrected on 15 December 2026:** the first version of this rule let a patient change any dose record about themselves, including one the hospital recorded. The checks below did not test that case. It was found and fixed while preparing A9; see [B5, part 2](b5-on-the-real-medplum.md). The server held no dose records when it was fixed.

## How we worked

1. **Read-only checks first.** These looked at whether the test patient has a phone number, and whether the main PattaCare system's WhatsApp reminder job runs. Both do, which matters for A6 (below).
2. **Practice copy.** The change was made on a copy of Medplum on the developer's computer, with two practice prescriptions. There were 18 checks with the practice patient's own sign-in, all passed. The mobile backend's medicines API was also run against it: list, today's dose, taken, taken again (no second record), undo, and skipped with a reason all worked.
3. **The server.** The same script ran first as a dry run, which showed the rule before and after and wrote nothing. Then it ran for real, and the rule was read back. Then the checks were run with the test patient's own sign-in.

## Checks on the server (first version of the rule)

| Check, as the test patient | Result |
| --- | --- |
| Search own prescriptions | Allowed (none yet; they come with A6) |
| Create a prescription | Refused |
| Read medicine details; create one | Allowed; refused |
| Record own dose answer | Allowed |
| Record a dose answer for another patient | Refused |
| Undo own dose answer (entered in error) | Allowed |
| Move own dose answer to another patient | Refused |
| Delete own dose answer | Refused |
| Search dose answers | Only the patient's own |
| Search all patients; read another patient | Only own record; refused |
| Read readings (A9 not done yet) | Refused |
| Change own Patient record | Refused |

All 16 passed. The one test dose answer was deleted afterwards with the backend's own account, so no test data was left behind.

## Why A6 is waiting

The main PattaCare system sends WhatsApp medicine reminders for every active prescription in Medplum. Adding test prescriptions would change the WhatsApp messages some patients get today. This project does not touch WhatsApp, so management decides first. The findings were reported to them separately.

Until A6 there are no prescriptions to show. The Medicines screen on the phone was not tested again after A5; that comes with the full test after A6.

## What is next

- **A6** after management's decision, then the full Medicines test on the phone.
- **A9** (readings) was done next: [B5, part 2](b5-on-the-real-medplum.md). Then **A10** and **A14**.
