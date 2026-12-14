# Blitz AI

Android companion app prototype for World of Tanks Blitz.

## Current prototype (0.1.0)

- Jetpack Compose dark interface
- Five navigation sections: Home, AI Coach, Tactics, Statistics, Tanks
- Placeholder screens clearly identify modules not yet connected

## Build

Requirements:
- JDK 17
- Android SDK 36
- Gradle 8.13
- Android Gradle Plugin 8.13.2

Build a debug APK:

```bash
gradle :app:assembleDebug
```

Output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## GitHub Actions

Push this repository to GitHub. The workflow at `.github/workflows/build.yml`
builds a debug APK and uploads it as an Actions artifact.

## Important

This is an initial UI prototype. It does not yet connect to Wargaming services,
parse replays, capture the screen, or provide AI-generated tactical advice.
Those modules require separate implementation, testing, and (for cloud AI)
backend credentials. Never commit API keys or passwords to this repository.
