# Pattacare Android app

Native Android app for patients, written in Kotlin with Jetpack Compose and Material 3. Screens: Today, Medicines, Readings, Check-in and Profile. See [step A0](../docs/steps/a0-android-setup.md) and [decision 0008](../docs/decisions/0008-android-app-structure.md).

## Modules

| Module | What it holds |
| --- | --- |
| `app` | Start screen, navigation, screens |
| `core/designsystem` | Colours, themes, text styles, logo |
| `core/ui` | Screen parts that several tabs use |
| `core/model` | Shared data types |
| `core/network` | The connection to the mobile backend |
| `core/data` | Repositories |
| `core/database` | The medicines, readings and today's check-in saved on the phone |
| `core/reminders` | Medicine and check-in reminders, and background sending |
| `feature/signin` | The sign-in screens |
| `feature/today` | The Today tab |
| `feature/medicines` | The Medicines tab |
| `feature/readings` | The Readings tab |
| `feature/checkin` | The Check-in tab |

## What you need

- JDK 21
- The Android SDK with platform `android-37.2` (`sdkmanager "platforms;android-37.2"`)
- A `local.properties` file with `sdk.dir=/path/to/Android/Sdk`. Git ignores it.

## Commands

Run from this folder:

```bash
./gradlew spotlessApply      # format the code
./gradlew spotlessCheck lint test assembleDebug   # the same checks as GitHub
./gradlew installDebug       # install on a running emulator or phone
```

Debug builds talk to the mobile backend on the computer running the emulator, at `http://10.0.2.2:8010/`. Start the backend first (see [backend/README.md](../backend/README.md)).

Release builds need the backend's https address:

```bash
./gradlew assembleRelease -Ppattacare.apiBaseUrl=https://your-backend/
```

The hospital's phone number, shown on the sign-in screens for help, is set the same way (digits and `+` only). Without it, the call buttons are hidden:

```bash
./gradlew assembleDebug -Ppattacare.hospitalPhone=+91XXXXXXXXXX
```
