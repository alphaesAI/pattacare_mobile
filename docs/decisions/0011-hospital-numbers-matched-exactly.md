# 0011. Hospital numbers are matched exactly; login emails come from the Patient record

- **Status:** Accepted
- **Date:** 15 December 2026
- **Replaces:** part of [0004](0004-patient-sign-in-with-medplum-accounts.md) (the hidden login email)

## Context

The app and backend changed every hospital number (MRN) to capital letters, and made each patient's hidden login email from the MRN in small letters.

The first test with the real Medplum showed that this does not fit the hospital's records:

- Hospital numbers are stored as typed, with small letters (`abc12345`), mixed letters (`ABc_02`) and underscores.
- Medplum compares identifiers letter for letter, so `ABC12345` does not find `abc12345`.
- Two different patients can have numbers that differ only in capitals (`abc123456` and `ABC123456`). Made from the MRN in small letters, both would get the same login email.

## Options

1. **Try capitals and small letters.** Simple, but it cannot tell `abc123456` from `ABC123456`.
2. **Ask the hospital to clean the numbers.** Right in the long term, but outside this project, and the app must work with the records as they are.
3. **Match the number exactly as stored, and make the login email from the Patient record's id.** The id is unique and never changes.

## Decision

Option 3:

- The app keeps the number exactly as typed: letters in either case, digits, dashes and underscores. The keyboard no longer switches to capitals. A hint says: "Type it exactly as on your papers, with the same capital and small letters."
- The backend matches it exactly. Only spaces at the ends are removed.
- The hidden login email is `patient-<Patient id>@patients.pattacare.com`. Sign-in first finds the one patient with the number, then signs in.
- An unknown number gets the same answer as a wrong password, and counts towards the lock the same way, so numbers cannot be probed.

## Consequences

- Patients must type the number with the right capitals. The hint and the "Where do I find this?" help explain it, and staff can check the number when they give the code.
- Sign-in makes one more call to Medplum (finding the patient). This is small.
- Logins made with the old email cannot sign in. Only one test login existed; it was removed.
- If the hospital ever cleans its numbers, nothing here needs to change.
