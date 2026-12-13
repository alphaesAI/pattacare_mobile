# 0001. A patient-only native Android app in Kotlin, built from scratch

- **Status:** Accepted
- **Date:** 12–13 December 2026

## Context

Patients need to send device readings, answer a daily check-in and get medicine reminders from their phone. An earlier attempt put A2UI check-in cards on the patient's web page; the user decided that was the wrong direction, because the goal is a phone app. An older demo Android app also exists elsewhere. It is offline, uses fake data and was made by another person.

## Options

1. Keep improving the patient web page.
2. Build on the older demo Android app.
3. Build a new native Android app.
4. Build a cross-platform app (for example React Native) for Android and iPhone at once.

## Decision

Option 3: a new **native Android app in Kotlin**, from scratch, without code from the older demo app. **Patients only**, no role-based logins. Name **Pattacare**, English first, using the web app's colours and logo. iPhone may follow later.

## Why

- The user asked for Android first, native Kotlin, built to industry standards.
- Native Android gives the most reliable access to Health Connect, notifications and exact alarms, which the readings and reminders depend on.
- Starting fresh avoids carrying over demo shortcuts, such as fake data and no encryption.
- One user type keeps the app simple and its access rules strict.

## Consequences

- iPhone users are not covered yet.
- Staff features stay in the web dashboard.
- Planned stack: Kotlin, Jetpack Compose, Material 3, Google's recommended app architecture, Hilt, Retrofit and OkHttp, Room, Coroutines and Flow, WorkManager, AlarmManager, encrypted storage for sign-in tokens.
