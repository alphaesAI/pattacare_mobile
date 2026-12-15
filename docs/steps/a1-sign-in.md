# Step A1: Sign-in screens

- **Date:** 13 December 2026
- **Status:** Done (against the stand-in Medplum)
- **Decision:** [0009](../decisions/0009-keeping-the-patient-signed-in-on-the-phone.md)

## Why

Every other screen needs a signed-in patient. Sign-in is also the most sensitive part of the app: it handles the password and the tokens that open the patient's health records. It must be safe, and it must be easy for people who are recovering from surgery, often older, often tired, and sometimes not used to apps.

## Decisions made with the user

| Question | Choice |
| --- | --- |
| Where the sign-in is kept | Only the refresh token is saved, encrypted with a key in the phone's Android Keystore. The access token is kept in memory only. |
| Fingerprint or PIN lock | Not now. The patient stays signed in until they sign out, or the hospital ends the session. |
| Forgot password | "Call the hospital". The hospital gives a new code, and the patient sets up again. The call button shows only when the hospital's number is set in the build. |
| Languages | English only for now. All text is in resource files, so other languages can be added without code changes. |
| Password | One field with a "Show" button instead of "type it twice". Shown by default when choosing it, so the patient sees what they type. |
| Look | The approved preview (v2): teal welcome screen, cards, line icons, large text and buttons |

## What was built

| Part | What it does |
| --- | --- |
| `:feature:signin` (new module) | Welcome, Sign in, Set up (2 steps), You're all set, Too many tries, Forgot password |
| `:core:data` session | Keeps the session: signs in, sets up, renews tokens, signs out. Saves the refresh token and hospital number encrypted. |
| `:core:network` | The sign-in calls, and two OkHttp parts: one adds the access token to each call, one renews it once when the backend says it has expired |
| `:core:designsystem` | Buttons, cards, notices, 15 line icons, a dark-mode logo, neutral card and bar colours |
| `:app` | Shows the sign-in screens or the app depending on the session. Profile shows the patient's name and number and a "Sign out" button with a confirm box. |

![The built screens: emulator photos and screens drawn by the tests](images/a1-screens.png)

The screens marked "emulator" were photographed on an Android 16 emulator. The others block screenshots (see below), so they were drawn by a test instead.

## Made easy to use

- **Set up in two short steps**: hospital details, then a password. A bar shows "Step 1 of 2".
- **"Where do I find this?"** opens a panel with an example of the discharge papers (with a made-up number), and the names the number may have ("MRN", "UHID").
- **Paste code** finds the code inside a copied message, for example "Your code is k7qm-3hxp."
- **The code is shown as `K7QM-3HXP`**, the way the hospital writes it. Small letters become capitals, and spaces and dashes are ignored.
- **The hospital number is kept exactly as typed**, with its capital and small letters, because the hospital may have two numbers that differ only in them. A hint under the field says so. (Changed on 15 December 2026; see decision [0011](../decisions/0011-hospital-numbers-matched-exactly.md).)
- **The hospital number is remembered** after the first sign-in. Next time only the password is asked, with "Change" for a different number.
- **Clear problems in plain words**, next to where they can be fixed. A wrong password is cleared; nothing else typed is lost. A short vibration on each failure.
- **No internet** says so, keeps everything typed, and the button says "Try again".
- **Too many wrong passwords** shows a calm "Signing in is paused" screen with a countdown, read out by screen readers as "14 minutes and 56 seconds".
- **The keyboard never hides the button.** The button stays above the keyboard.
- **Password managers** can fill and save the hospital number and password.
- **Large text, dark mode and screen readers** were checked. Every field reads out its name.

## Security

| Measure | Why |
| --- | --- |
| Access token in memory only; refresh token encrypted (AES-256-GCM) with a key that never leaves the phone's Keystore | A copy of the app's files is useless on another phone |
| Values that cannot be decrypted are deleted, and the patient signs in again | For example after a phone restore |
| Screenshots and the recent-apps preview are blocked on the setup and sign-in screens | The password and code cannot leak through screenshots or screen recordings. Checked: the emulator's screenshots of those screens came out black. |
| Tokens renewed once, by one request at a time; the old refresh token stops working | Many requests at once cannot use the same refresh token twice |
| A refused refresh signs the patient out with "Please sign in again"; a network problem does not | Patients are not signed out just because the signal is bad |
| Sign out clears the phone first, then tells the backend (at most 10 seconds) | Signing out works even without internet |
| The password is never saved, and is cleared after use | |
| No tokens in logs; the token object hides them when printed | |

## How it is built

- Google's recommended architecture, as in step A0: screen → view model → repository → network.
- **Text fields use `TextFieldState` with input rules** (`InputTransformation`). See "Problems found" for why.
- **Navigation** for the signed-out screens is one small graph in the sign-in module; the rest of the app only sees "signed in" or "signed out".
- **The hospital's phone number** is set at build time: `-Ppattacare.hospitalPhone=+91...`. Without it, the call buttons are hidden.

## Checks

| Check | Result |
| --- | --- |
| Code style and Android Lint (every warning is an error) on all six modules | Pass |
| Unit and screen tests: input rules, session (sign-in, renewal, sign-out, lock), encrypted storage, the token parts, both view models, the screens, Profile, colour contrast | All pass |
| Run on the emulator against the mobile backend with the stand-in Medplum: set up, open, Profile, sign out, sign in with the remembered number, wrong password, right password, restart (still signed in), 5 wrong passwords (paused), Forgot password, backend stopped (no internet) | Works |
| The saved file on the phone | Holds only the encrypted hospital number and refresh token; no readable token |
| The backend's log | No hospital number, password or token |

**Breaking the code on purpose.** Four faults were added one at a time, and the tests failed each time:

1. Two requests renewing the token at the same time.
2. The refresh token kept after sign-out.
3. A network problem signing the patient out.
4. Screenshot blocking turned off.

## Problems found during the step

- **Fast typing lost letters.** On the emulator, typing "test-0002" quickly gave "T02". The first version changed the text (to capitals, without spaces) after each key, outside the text field, which fights the keyboard. The fields now use Google's newer `TextFieldState` with the rules inside the field, the recommended way. Retested: fast typing keeps every letter of the hospital number and the code. Tests now type into the fields too.
- **Pasting took letters from the message.** "Your code: k7qm-3hxp" became a wrong code. Paste now finds the code itself. Found by a test.
- **Dark mode text was dark on dark.** The sign-in pages now set the text colour with the background. Cards, bars and dialogs had Material's default lavender tint; they now use Pattacare's neutral colours. Contrast tests were added for them.
- **"1 minutes".** The countdown's spoken text now uses proper singular and plural. Found by Lint.
- **A build tool bug** (KSP's "Number of loaded files in snapshots differs") appeared when the build settings changed. Incremental KSP is turned off in `gradle.properties`, the known workaround.

## Open: forgot password needs a backend change

Medplum's source (`packages/server/src/admin/invite.ts`, read on 13 December 2026) shows that an invite **does not change the password of a login that already exists**. The backend uses an invite in setup. So for a patient who forgot their password, a new code would be used up and the sign-in with the new password would fail. The stand-in Medplum does not show this.

The app's "Forgot password" screen is ready. The backend fix was built in step [B7](b7-password-reset.md); real use waits for approval A17.

## Not done yet

- The password reset in the backend (above).
- The hospital's phone number (approval A16). Builds without it hide the call buttons.
- Fingerprint or PIN lock, and other languages, by the user's decision.
- Testing with the real Medplum waits for approvals A1 to A4.
