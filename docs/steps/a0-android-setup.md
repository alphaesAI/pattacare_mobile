# Step A0: Android project setup

- **Date:** 13 December 2026
- **Status:** Done
- **Decision:** [0008](../decisions/0008-android-app-structure.md)

## Why

Before any feature screen is built, the app needs a sound base: the build, the modules, the look, the security settings and the checks. Getting these right now is much cheaper than changing them after many screens exist.

## Decisions made with the user

| Question | Choice |
| --- | --- |
| App ID on Google Play | `com.pattacare.patient` (debug builds add `.debug`, so both can sit on one phone) |
| Oldest Android version | Android 9 (API 28). It covers almost all phones in use, and lets us use modern security features. |
| Modules | Shared modules now (`design`, `model`, `network`, `data`). One module per feature is added when that feature is built. |
| Screenshots | Blocked on the sign-in screens only (from step A1). Patients may screenshot their medicines to show family. |

## What was built

| Part | What it does |
| --- | --- |
| `:app` | The app: start screen, bottom bar with Today, Medicines, Readings, Check-in and Profile, and the Profile screen's connection check |
| `:core:designsystem` | Pattacare's colours (teal, red, blue, ink), light and dark themes, text styles and the logo |
| `:core:model` | Plain Kotlin data types shared by all modules |
| `:core:network` | The only module that talks to the mobile backend (Retrofit and OkHttp) |
| `:core:data` | Repositories. Screens get data from these, never from the network directly. |

The four feature screens say what will appear there. The Profile screen calls the backend's `/health` and shows "Connected" or "Not connected" with a "Try again" button. This proves the whole path works: screen, view model, repository, network, backend.

![Today, Profile connected, Profile offline in dark mode, Medicines in dark mode](images/a0-screens.png)

## How it is built

- **Kotlin, Jetpack Compose and Material 3**, following Google's recommended app architecture: screen → view model → repository → network.
- **Hilt** connects the parts, so each part can be tested with a stand-in.
- **One version list**, `android/gradle/libs.versions.toml`. Every version was checked against the official repositories on 13 December 2026; stable releases only.
- **The Gradle wrapper is pinned by checksum.** A changed Gradle download is refused.
- **The app icon** is the Pattacare logo, as an adaptive icon with a monochrome layer for themed icons.

## Security settings

| Setting | Why |
| --- | --- |
| Release builds use https only; the backend address must start with `https://` or the build stops | Health data must never travel unencrypted |
| Debug builds may use plain http, but only to the developer's own computer (`10.0.2.2`, port 8010) | So the app can be tested against the backend running locally |
| No backups of app data, to the cloud or to a new phone | Sign-in tokens and health data must not leave the phone that way. Patients sign in again on a new phone. |
| No network logging, not even in debug builds | Requests hold tokens and health data |
| Release builds are shrunk and obfuscated by R8 | Smaller app (2.4 MB instead of 38 MB), harder to take apart |
| No analytics or tracking libraries | None are needed, and each would send data out of the phone |

The release app was unpacked and checked: it contains no developer address, and it has the https-only rule.

## Checks

| Check | Result |
| --- | --- |
| Code style (ktlint through Spotless) | Pass |
| Android Lint, with every warning treated as an error, on all five modules | Pass |
| Unit and screen tests (Robolectric, no phone needed): colour contrast in light and dark, the health call, the repository, the Profile view model, the screens and the bottom bar | 13 pass |
| Debug and release builds | Pass |
| Run on an Android 16 emulator: all tabs, connected, not connected, dark mode, app icon | Works (screenshots above) |

**Breaking the code on purpose.** Three faults were added one at a time, and the tests failed each time:

1. A backend that is not "ok" shown as connected.
2. The "Try again" button doing nothing.
3. Grey text too faint to read (contrast below 4.5 to 1).

A new GitHub workflow, `.github/workflows/android.yml`, runs the style check, lint, tests and debug build on every change under `android/`. Its actions are pinned to exact commits.

## Problems found during the step

- **Newer libraries need a newer Android SDK to compile.** The latest Compose and AndroidX releases need Android 17.2 (API 37.2) to compile. The app is compiled against 37.2 and targets Android 17 (API 37), as Google Play requires. It still runs on Android 9 and newer.
- **Hilt does not support Kotlin 2.5 yet.** Hilt 2.61, the newest release, reads Kotlin code only up to 2.4. Kotlin is kept at 2.4.21 and moves to 2.5 when Hilt supports it.
- **Port clash.** The first debug address used port 8001, which belongs to the main PattaCare web app's local setup. It was changed to 8010, the mobile backend's port.
- **The bottom-bar test** first tapped the screen title instead of the tab button, because both say the same word. The test now picks the selectable tab.
- **In dark mode the logo's teal "P" is faint** on the dark background. To be improved with a dark-mode logo when the screens get their real design.

## Not done yet

- **Dependency checksums** (`gradle/verification-metadata.xml`). This would make the build refuse a library download whose checksum changed. Not added in this step; to be decided with the user.
- **App signing and Google Play.** Release builds are not signed yet. This needs a Google Play developer account and a signing key (approval A15).
- **The release backend address.** The mobile backend is not hosted anywhere yet, so release builds have no real address. Nothing is deployed in this stage.
- Screenshot blocking on the sign-in screens comes with step A1.
