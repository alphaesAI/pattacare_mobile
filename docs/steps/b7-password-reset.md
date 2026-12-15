# Step B7: password reset in the backend

- **Date:** 13 December 2026
- **Status:** Built and tested against the stand-in Medplum. Tested on the real Medplum on 15 December 2026 (approval A17 part 2); see [B3, part 2](b3-on-the-real-medplum.md).
- **Decision:** [0004, patient sign-in with Medplum accounts](../decisions/0004-patient-sign-in-with-medplum-accounts.md) (updated)

## Why

In step A1, reading Medplum's source showed that its invite **does not change the password of a login that already exists**. Setup uses the invite. So a patient who forgot their password and got a new code would use up the code and still not be able to sign in. The stand-in Medplum used in tests changed the password anyway, so the tests did not show the problem.

## What was researched

Medplum's server source (`packages/server/src`, main branch, read on 13 December 2026):

| Way to set a password | Result |
| --- | --- |
| `POST /admin/projects/setpassword` with `email` and `password` | **Chosen.** For project admins. Sends no email. Refuses passwords found in data leaks. Ends all of that user's sign-ins. |
| `/auth/resetpassword`, then `/auth/setpassword` | Not usable. The reset secret is only sent by email, and patient logins have no real email. |
| The member "reset password" action | Not usable. It always sends an email. |
| `/admin/super/setpassword` | No. It needs a super-admin account, which is far too powerful for the backend. |
| Delete the login and invite again | No. Risky, and the login's history is lost. |

## What was built

| Part | Change |
| --- | --- |
| `medplum/client.py` | New `set_password(email, password)`, calling `/admin/projects/setpassword`. A refused password becomes "choose a different password". |
| `auth/service.py` | Setup now always sets the password after the invite. The same path serves the first setup and a forgotten password. The code is marked used only after the password is set. |
| `tests/fake_medplum.py` | Now acts like the real Medplum: the invite keeps an existing login's password (and does not even check the new one), and `setpassword` sets it and ends that user's other sign-ins. |

Nothing changes in the app or in the staff command. Staff still run `issue-code <MRN>`, and the patient uses "First time here? Set up the app".

## How it works

1. A patient calls the hospital. Staff check who they are (for example name, date of birth and surgery date), then give a new code. The new code replaces any older unused one.
2. The patient enters their hospital number, the new code and a new password.
3. The backend checks the code (at most 5 wrong tries, 72 hours), reserves it, runs the invite, then sets the password.
4. Medplum ends the patient's sign-ins on every other phone. This helps when a phone was lost.
5. If Medplum refuses the password, the code becomes usable again and the patient sees "Choose a different password".

## Checks

| Check | Result |
| --- | --- |
| New tests written first, against the corrected stand-in | All 5 failed before the fix, showing the problem |
| New tests after the fix: the new password works and the old one does not; old phones are signed out; a leaked password keeps the code and the old password; a code works only once; first setup also sets the password | Pass |
| All backend tests, ruff, mypy (as in GitHub) | Pass (290 tests) |

**Breaking the code on purpose.** Setting the password outside the error handling, so that a refused password would leave the code used up, made the leaked-password test fail. The first try did not fail. The stand-in's invite still refused leaked passwords for existing logins, which the real one does not do. The stand-in was corrected, and the fault was then caught.

**One unexplained failure.** In about 25 full runs, one test failed twice, each time on the first run after a file changed. Its name was not captured, and it could not be repeated in 13 more runs. The check-in, medicine and reading API tests use the real clock and are the likely cause. Test output is now saved on every run, so the name is captured if it happens again.

## Before real use

- Approval A17: the staff process, and permission for the backend's Medplum account (a project admin) to set patient passwords.
- Check, read only, that the server's Medplum version has `/admin/projects/setpassword`. Only the newest source was read.
