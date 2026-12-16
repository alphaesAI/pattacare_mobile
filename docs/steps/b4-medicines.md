# Step B4: medicines

- **Date:** 13 December 2026
- **Commit:** `feat(backend): add medicines and dose answers` (see the git history)
- **Status:** Built and tested against the stand-in Medplum. A5 is done on the real Medplum (15 December 2026); see [B4, part 2](b4-on-the-real-medplum.md). A6 to A8 are in [approvals.md](../approvals.md).

## Why

Medication reminders are one of the app's three features. The patient sees their medicines, is reminded at the right time, and records each dose as taken or skipped. The care team can then see who is taking their medicines.

## Decisions made with the user

| Question | Decision |
| --- | --- |
| Answering late | Allowed until the end of that day. Shown as "taken late" when it is more than 60 minutes after the dose time. |
| Wrong tap | Undo within 10 minutes. The record is marked `entered-in-error`, as FHIR requires, not deleted. |
| Skip reason | Optional: felt unwell, forgot, ran out, doctor told me to stop, other |
| Double reminders with WhatsApp | To be handled later in the main PattaCare project (approval A8) |

Also chosen in this step, each a setting that can be changed:

- A dose can be recorded from **2 hours before** its time, not earlier. This stops a night dose being marked taken in the morning by mistake.
- A dose can only be answered on **its own day**. An answer given without internet may arrive up to 3 days later (since step [A8](a8-unsent-answers.md)).
- Times are read in the hospital's time zone, **Asia/Kolkata** by default.

## Where the data lives

| What | FHIR record | Written by |
| --- | --- | --- |
| Prescription | `MedicationRequest` | Doctor or nurse (no screen yet: approval A7) |
| One dose taken | `MedicationAdministration`, status `completed` | The app, through the backend, with the patient's own token |
| One dose skipped | `MedicationAdministration`, status `not-done`, optional reason in `statusReason` | The same |
| Undone answer | The same record, status `entered-in-error` | The same |
| Missed | Not stored. Worked out: no answer 60 minutes after the dose time. | Nobody |

Each dose record also holds:

- the dose ID as an `identifier`, which stops duplicates (see below)
- the prescription in `request`
- the patient in `subject` and `performer`
- the planned dose time in an extension, because FHIR R4 has no field for it
- the time the patient answered in `effectiveDateTime`

## How dose times are worked out

The same rules as the main PattaCare backend's WhatsApp reminders, so both agree. One difference: exact times are kept instead of being rounded.

| Prescription says | Dose times |
| --- | --- |
| Exact times (`timeOfDay`), e.g. 09:00 and 21:30 | Those exact times |
| Morning, afternoon, night or meal codes (`when`) | 08:00, 13:00, 20:00 |
| Once, twice, three or more times a day | 08:00 / 08:00 and 20:00 / all three |
| A code such as BID or TID | As above |
| When needed | Listed, no doses, no reminders |
| Less than daily, or free text only | Listed with its instructions, no doses, no reminders |

Start and end dates come from `boundsPeriod`, from `boundsDuration` (days or weeks, counted from the prescription date), or from `dispenseRequest.validityPeriod`. An end date with no time includes the whole of that day.

## How duplicates are stopped

Every dose has a fixed ID: the prescription ID plus the dose time in UTC, for example `mr-1_202612130230`. The record is saved with FHIR **conditional create** (`If-None-Exist: identifier=<dose ID>`). If the phone sends the same answer twice, for example after a bad connection, Medplum returns the record that already exists, so only one is saved. If two phones answer differently at the same moment, the second gets "already answered".

Undo moves the record's identifier to a separate system, so the dose can be answered again.

## What was built

| Part | File | What it does |
| --- | --- | --- |
| Endpoints | `api/medicines.py` | `GET /v1/medicines`, `GET /v1/medicines/today`, `POST /v1/medicines/doses`, `DELETE /v1/medicines/doses/{dose_id}/answer` |
| Dose time rules | `medicines/schedule.py` | Prescription to medicine and dose times, start and end dates, dose IDs |
| Medicine rules | `medicines/service.py` | Statuses, answering, too early, already answered, undo |
| Medplum calls | `medplum/client.py` | Search, conditional create and versioned update with the patient's token. A refusal by the access policy is logged as a setup problem. |
| Shared API parts | `api/common.py` | The bearer token and plain error messages, now shared by sign-in and medicines |
| Settings | `config.py` | Time zone, missed after, early, undo. `tzdata` was added so time zones work in any container. |

## Safety choices

- Every Medplum call uses the **patient's own token**. Medplum's access policy is the main protection. The backend also filters by the signed-in patient as a second check.
- A dose can only be answered if it is really in the patient's schedule today, so a made-up or another patient's dose ID gets "not found".
- Dose IDs are checked against a strict pattern before use.
- Logs never contain medicine names, patient IDs or dose IDs.

## Checks

- **150 tests pass**, 67 of them new (38 for dose times, 29 end to end). Ruff, ruff format and strict mypy pass.
- **The tests were proven to catch faults:** with duplicate protection removed, with undo allowed forever, and with the too-early check removed, a test failed each time.
- The stand-in Medplum now acts like the patient access policy: a patient's token only ever sees that patient's records. A test checks that another patient's medicines are never shown.

## To confirm on the real Medplum (with approval)

- Conditional create (`If-None-Exist`) on MedicationAdministration with a patient token, including two requests at the same moment
- The `effective-time` search on MedicationAdministration
- That Medplum accepts our extension for the planned dose time
- The access policy rules for these resource types (approval A5)

## Not done yet

- Reminders on the phone: the Android app sets them from `GET /v1/medicines` (Android steps)
- The doctors' "Prescribe" screen (approval A7) and no double WhatsApp reminders (approval A8), both in the main PattaCare project
- Showing the care team which doses were missed
