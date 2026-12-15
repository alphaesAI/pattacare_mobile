# Step B3, part 2: sign-in on the real Medplum server

- **Date:** 14 and 15 December 2026
- **Status:** Done. Approvals A1 to A4 and A17 part 2 in [approvals.md](../approvals.md).
- **Decisions:** [0003](../decisions/0003-use-the-shared-medplum-server.md), [0004](../decisions/0004-patient-sign-in-with-medplum-accounts.md), new [0011](../decisions/0011-hospital-numbers-matched-exactly.md)

## Why

Until now, sign-in was tested only against the stand-in Medplum in the tests (decision 0006). Management approved the server changes on 14 December 2026, so this step connects the mobile backend to the real Medplum server, one item at a time, and tests it on a real phone.

## How we worked

- **The existing database and patients only.** No new database and no new patients. The test used a patient record that was already on the server.
- **Read-only check first.** Before any change, the server was looked at without changing anything: the Medplum version, the projects, and how patients and hospital numbers are stored.
- **Practice first.** Each change was first made on a copy of Medplum (the same version) on the developer's computer, with test probes. Only then was it made on the server.
- **Backup first.** A full backup of the server database was taken before the first change.
- **One item at a time,** each after the team's OK: A1, A2, A3, then A4.
- A server problem found during the read-only check was fixed with the team's OK, after the backup. It is not described here, because this repository is public; it was reported separately.

## What was set up on the server

| Item | What | Check |
| --- | --- | --- |
| A1 | The mobile backend's own account, a project admin of the PattaCare project only | It signs in, finds a test patient by hospital number, and cannot see other projects |
| A2 | The patients' sign-in account: no secret and no rights of its own | It cannot be used on its own to get access |
| A3 | The access rule: a patient can read only their own Patient record, and change nothing | All probes passed on the practice copy before it went to the server |

The backend's secret is kept only in its local settings file, which git ignores. It is never in the app or in this repository.

## A4: the test on a real phone

The app ran on an Android 13 phone over USB. The backend ran on the developer's computer and reached Medplum through a secure tunnel.

| Check | Result |
| --- | --- |
| A one-time code from the command, then first-time setup in the app | Pass |
| Profile shows the right patient and hospital number | Pass |
| Sign out, then sign in again | Pass |
| Wrong password | Refused, with "The hospital number or password is not correct" |
| The same hospital number with different capital letters | Refused |
| With the patient's own sign-in: read own record | Allowed |
| Search all patients | Only the patient's own record is found |
| Search other patients by their hospital numbers (3 tried) | None found |
| Read readings, check-ins, staff or prescriptions | Refused (prescriptions come with A5) |
| Change own record, or create a record | Refused |
| Forgot password (A17 part 2): a new code sets a new password | Pass |
| After the reset: the old password | Refused |
| After the reset: the same code again | Refused |
| After the reset: sign-ins made before it, on any phone | Ended at once |

The Medicines tab shows "Pattacare is not available right now". That is expected until A5 lets patients read their prescriptions.

## What we found and fixed

**Hospital numbers were changed to capitals.** The app and the backend turned every hospital number into capital letters, and made the hidden login email from it. On the real server, hospital numbers are stored as typed, with small letters, mixed letters and underscores, and Medplum compares them letter for letter. So the test patient could not be found. Worse, two different patients can have numbers that differ only in capitals, and both would have got the same login email.

The fix (decision [0011](../decisions/0011-hospital-numbers-matched-exactly.md)):

| Part | Change |
| --- | --- |
| App, `InputRules.kt` and `Fields.kt` | The number is kept exactly as typed. Underscores are allowed. The keyboard no longer switches to capitals. A hint under the field: "Type it exactly as on your papers, with the same capital and small letters." |
| Backend, `auth/codes.py` | The number is matched exactly; only spaces at the ends are removed. The hidden login email is made from the Patient record's id. |
| Backend, `auth/service.py` | Sign-in finds the one patient with that number first. An unknown number gets the same answer as a wrong password, and counts towards the lock the same way. |
| Tests | Numbers keep their letters; numbers that differ only in capitals are two patients with two logins; wrong capitals are refused. A fault put in on purpose (one email for everyone) made three tests fail. |

**A test that failed by chance.** The readings test that checks the logs never contain the reading's numbers failed about once in 12 runs. The app was right: a random request id happened to contain "113". The numbers are now checked in every log field except the random ones (request id, time and duration). 15 runs of all tests in a row then passed.

The one test login made before the fix, with the old kind of email, was removed from the server. Its patient record was not touched.

## Checks

- Backend: formatting, lint, types and 295 tests pass.
- Android: formatting, lint and all unit tests pass.
- On the phone: everything in the A4 table above.

## What is next

- **A5 and A6:** let patients read their prescriptions and record doses, add test prescriptions for the test patient, then test the Medicines screen on the phone.
- **A9, A10 and A14** after that.
- The backend still runs only on the developer's computer. Running it on a server next to Medplum is planned later, with the team's OK.
