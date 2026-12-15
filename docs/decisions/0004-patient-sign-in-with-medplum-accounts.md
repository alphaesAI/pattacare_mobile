# 0004. Patient sign-in with MRN and password, passwords kept by Medplum

- **Status:** Accepted (13 December 2026, including the four settings)
- **Date:** 13 December 2026
- **Research:** [research/medplum-sign-in.md](../research/medplum-sign-in.md)

## Context

Patients sign in with their **hospital number (MRN)** and a password. The hospital gives each patient a **one-time code**, and the patient creates their own password. Patients must see only their own records.

## Options for where passwords are kept

1. **Medplum keeps them.** Each patient gets a Medplum login. Medplum checks the password, and Medplum's access rule limits the patient to their own records.
2. **The mobile backend keeps them** in its own database, and limits the patient's data itself.

## Decision

Option 1, chosen by the user.

## Why

- Password storage and checking are done by Medplum, which is built and tested for it, instead of by our own new code.
- Medplum itself blocks other patients' records, so a bug in our backend cannot expose them.

## How it works

1. **One-time code.** Staff create a code for a patient (a command at first, a web screen later). It is 8 characters and easy to read, for example `K7QM-3HXP`. It is single use, and is stored only in hashed form.
2. **Activation.** The patient enters MRN, code and a new password. The backend checks the code, then creates the patient's Medplum login with that password through Medplum's invite, without sending any email. The code is then marked used.
3. **Hidden login email.** Medplum's password login needs an email, so each login uses an internal address made from the Patient record's id, such as `patient-<id>@patients.pattacare.com`. The patient never sees it, and no email is ever sent to it. (Until 15 December 2026 it was made from the MRN; see decision [0011](0011-hospital-numbers-matched-exactly.md).)
4. **Sign-in.** The patient enters MRN and password. The backend checks its own lock, then signs in to Medplum with the authorization-code flow and PKCE, and returns the patient's own tokens to the app.
5. **Using the app.** Each request carries the patient's token. The backend passes it to Medplum, and Medplum's access rule allows only that patient's records.
6. **Staying signed in.** Tokens are kept in Android's encrypted storage and renewed automatically. Sign-out ends the session in Medplum as well.
7. **Forgot password.** Staff check who is calling, then give a new one-time code, and the patient sets a new password the same way as at first setup. Because Medplum's invite never changes an existing login's password, the backend always sets the password with Medplum's `/admin/projects/setpassword` after the invite (step B7, 13 December 2026). This also ends the patient's sign-ins on other phones.
8. **Leaving the programme.** Staff remove the patient's access.

The backend's own Medplum account is used only to create patient logins and one-time codes. It stays on the server, never in the app.

## Settings

| Setting | Value |
| --- | --- |
| One-time code valid for | 72 hours, at most 5 wrong tries |
| Wrong passwords before a lock | 5, then locked for 15 minutes |
| Stay signed in for | 14 days |
| Internal email domain | `patients.pattacare.com` |

## Consequences and risks

- **Rate limit.** Medplum allows 5 sign-ins per minute per IP address and has no account lock. All patients sign in through the backend, so Medplum sees one IP for all of them. The backend therefore needs its own per-MRN lock, and Medplum's limit for the backend must be reviewed before real use.
- **Answered from Medplum's source (13 December 2026):** the invite cannot change the password of an existing login; `/admin/projects/setpassword` is used instead (step B7).
- **To verify on the server:** that its Medplum version has `/admin/projects/setpassword`, whether refresh tokens are replaced on each use, and that Medplum accepts the internal email format.
