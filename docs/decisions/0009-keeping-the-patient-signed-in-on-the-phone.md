# 0009. Keeping the patient signed in on the phone

- **Status:** Accepted
- **Date:** 13 December 2026

## Context

The backend gives the app a short-lived access token and a longer-lived refresh token (decision [0004](0004-patient-sign-in-with-medplum-accounts.md)). Patients use the app every day for weeks after surgery, so asking for the password each time is not acceptable. The tokens open health records, so where and how they are kept matters.

## Options

1. **Save both tokens in plain app storage.** Simple, but anyone with a copy of the app's files has the tokens.
2. **Jetpack Security's `EncryptedSharedPreferences`.** Google has deprecated it.
3. **Access token in memory only; refresh token encrypted with an Android Keystore key, saved in DataStore.** This is Google's current advice and what the OWASP mobile guidance (MASVS-STORAGE, MASVS-CRYPTO) expects.
4. **Option 3 plus a fingerprint or PIN to open the app.** Safer on a shared phone, but one more step for patients. The user chose not to do it now.

## Decision

Option 3:

- The key is AES-256-GCM, made in and never leaving the Android Keystore (alias `pattacare_session_v1`).
- Only the refresh token and the hospital number are saved. The password never is.
- The access token is renewed 30 seconds before it ends, or once after the backend refuses it, by one request at a time.
- A refused refresh signs the patient out with "Please sign in again". A network problem keeps the patient signed in.
- Sign-out clears the phone first, then tells the backend.
- Screenshots are blocked on the screens where the password or code is typed.

## Consequences

- A phone restore or a new phone means signing in again, because the key does not move. App backups are already off (step A0).
- Anyone holding an unlocked phone can open the app. A fingerprint or PIN lock can be added later without changing this design.
