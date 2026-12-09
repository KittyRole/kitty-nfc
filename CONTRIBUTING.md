# Contributing to Kitty NFC-UID

Thanks for your interest in improving the project!

## Getting started

1. Fork and clone the repository.
2. Open it in Android Studio, or build from the command line with
   `./gradlew :app:assembleDebug` (JDK 17, Android SDK compileSdk 36).

## Guidelines

- **Language & UI:** Kotlin + Jetpack Compose (Material 3). Keep all
  user-facing strings in `res/values/strings.xml` and provide a matching
  `values-zh-rTW` translation.
- **Safety:** All privileged / reflective platform calls must be guarded so an
  unsupported device fails gracefully — never crash.
- **Scope:** This app emulates the UID the phone itself presents. Do not add
  features that forge physical cards or that facilitate unlawful use.
- **Style:** Follow the official Kotlin code style (`kotlin.code.style=official`).
  Run a `./gradlew lint` before opening a PR.

## Device compatibility

If you test on a device not in the allow-list (`DeviceCatalog`), please report
the manufacturer, model, Android version and whether emulation worked — it
helps expand support.

## Commit messages & PRs

Keep commits focused and describe the "why". Reference related issues where
applicable.
