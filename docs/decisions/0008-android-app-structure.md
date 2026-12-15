# 0008. The Android app's structure

- **Status:** Accepted
- **Date:** 13 December 2026

## Context

The app will grow to sign-in, medicines with reminders, device readings with Health Connect, and the check-in cards. Its structure must keep these parts separate, testable and safe, and must follow what Android developers expect, so that new team members can work on it.

## Options

1. **One module.** Simple at first, but everything can depend on everything, builds get slow, and tests need the whole app.
2. **Shared modules now, one module per feature later.** This follows Google's "Now in Android" sample and the official modularisation guide.
3. **A module for every layer of every feature from the start.** Too much structure for an app with empty screens.

## Decision

Option 2, with Google's recommended architecture inside each part:

- `:app` holds the start screen, navigation and the screens.
- `:core:designsystem`, `:core:model`, `:core:network` and `:core:data` are shared.
- Each feature gets its own module when it is built, for example `:feature:medicines` in step A2.
- Screen parts that more than one feature needs are in `:core:ui` (added in step A5), so features still do not depend on each other.
- Screens talk to view models, view models to repositories, and repositories to the network. Hilt connects them.

## Why

- Only `:core:network` can make network calls, so it is easy to check what leaves the phone.
- Each part can be tested with a stand-in, without a phone or a server.
- Features cannot reach into each other.
- Builds stay fast, because Gradle only rebuilds the modules that changed.

## Consequences

- A little more build setup than a single module.
- Some shared build settings are repeated in each module's build file. If more feature modules make this a burden, they move into a shared "convention plugin".
