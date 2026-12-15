# Step B5: device readings

- **Date:** 13 December 2026
- **Commit:** `feat(backend): add device readings` (see the git history)
- **Status:** Built and tested against the stand-in Medplum. A9 is done on the real Medplum (15 December 2026); see [B5, part 2](b5-on-the-real-medplum.md). A10 and A11 are in [approvals.md](../approvals.md).
- **Design:** [decision 0005](../decisions/0005-first-devices-and-how-readings-arrive.md). **Research:** [devices](../research/devices.md)

## Why

Device readings are one of the app's three features. Patients at home measure blood pressure, oxygen with pulse, and weight. The care team sees the readings in the existing PattaCare dashboard and can act early.

## Decisions made with the user

| Question | Decision |
| --- | --- |
| Out-of-range readings | Saved and marked high or low using standard ranges. A doctor must confirm the ranges (approval A10). |
| What the patient sees | "This is outside the usual range. If you feel unwell, call the hospital." This is a draft until a doctor approves the wording. (Until 15 December 2026 it said "Your care team will see it", but nobody is alerted to a reading while A11 is on hold.) |
| How old a typed reading may be | Up to 7 days. Health Connect readings: up to 30 days. |
| Wrong entry | Delete a typed reading within 10 minutes. It is marked `entered-in-error`, not removed. |

## What was checked first (read only)

- The main PattaCare test data uses the standard LOINC codes for vital signs. This step uses the same codes.
- The web dashboard reads all of a patient's `Observation` records, so readings from the app appear there without any change to the web app.

## How a reading is saved

Each reading is a FHIR `Observation` in the **vital-signs** category, following the FHIR vital-signs profile:

| Reading | LOINC code | Unit (UCUM) | Refused outside | Marked high/low outside (draft) |
| --- | --- | --- | --- | --- |
| Blood pressure | 85354-9, with systolic 8480-6 and diastolic 8462-4 as parts of one record | mm[Hg] | systolic 50–260, diastolic 30–160, and systolic must be above diastolic | systolic 90–139, diastolic 60–89 |
| Oxygen | 59408-5 and 2708-6 | % | 50–100 | below 95 |
| Pulse | 8867-4, its own record, also when measured with blood pressure or oxygen | /min | 30–220 | 60–100 |
| Weight | 29463-7 | kg, one decimal | 2–300 | never |

Each record also holds:

- the patient, in `subject` and `performer`, which marks it as patient-reported
- **when it was measured** (`effectiveDateTime`) and when it was received (`issued`)
- the **source** as a tag: `manual` or `health_connect`. Readings without the tag came from the hospital and are shown as `clinic`.
- the device name when known, e.g. "Omron"
- an identifier made from the source and the phone's ID for the reading

## How copies are stopped

Health Connect gives every record its own ID. For a typed reading, the phone makes a one-time ID. The backend saves with FHIR **conditional create** on that identifier, as in step B4. If the phone sends a reading again, or the next Health Connect sync sends the same records, Medplum returns what already exists and the answer says `already_saved`. A pulse sent with blood pressure or oxygen gets the same identifier plus `#pulse`.

## Batches

`POST /v1/readings` takes 1 to 100 readings, so one Health Connect sync is one request. Every reading gets its own result: `saved`, `already_saved`, or `refused` with a reason the patient can read. One bad reading never stops the others.

## Deleting a wrong entry

Only readings the patient **typed in**, within **10 minutes** of saving. The record and its pulse are marked `entered-in-error`, and the identifier moves to a separate system. Health Connect readings cannot be deleted from here, because the next sync would bring them back; they are corrected in Health Connect. Readings from the hospital cannot be deleted.

## What was built

| Part | File | What it does |
| --- | --- | --- |
| Endpoints | `api/readings.py` | `POST /v1/readings`, `GET /v1/readings`, `DELETE /v1/readings/{id}`. Each reading type has its own checked body. |
| Reading rules | `readings/model.py` | Codes, units, refused values, draft high/low ranges, reading to FHIR and back |
| Reading service | `readings/service.py` | Time checks, saving without copies, listing, deleting |
| Medplum calls | `medplum/client.py` | `create` now says whether the record is new; new `read` for one record. Another patient's record looks the same as a missing one. |
| Settings | `config.py` | How old a reading may be, and the delete time |

## Safety choices

- The **patient's own token** for every Medplum call, and the backend also checks that each record belongs to the signed-in patient.
- The patient sees only **vital signs**, not other hospital records such as risk scores (approval A9).
- Times are checked: not in the future (5 minutes allowed for phone clocks), not too old.
- Device names cannot contain control characters, and IDs follow a strict pattern.
- Logs never contain values, device names, patient IDs or reading IDs.

## Checks

- **215 tests pass**, 65 of them new (30 for the reading rules, 35 end to end). Ruff, ruff format and strict mypy pass.
- **The tests were proven to catch faults:** with copy protection removed, with Health Connect readings made deletable, and with systolic allowed below diastolic, tests failed each time.
- The stand-in Medplum acts like the access policy for Observations: a patient only ever sees and changes their own.

## To confirm on the real Medplum (with approval)

- Conditional create on Observation with a patient token
- That Medplum keeps our `meta.tag` for the source
- That an access policy can limit Observation to the vital-signs category (approval A9)

## Not done yet

- Reading from Health Connect and the screens: in the Android steps
- Alerts and "patient reported" on the dashboard (approval A11), in the main PattaCare project
- The doctor's confirmation of the ranges and message (approval A10)
