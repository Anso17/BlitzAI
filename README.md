# Blitz AI

Android companion app for World of Tanks Blitz. The project is built as a native Android application with Kotlin and Jetpack Compose.

## Current build

- Version: 0.3.0
- Five sections: Home, AI Coach, Tactics, Statistics, Tanks
- On-device AI integration: Gemma 4 E2B-it through Google's LiteRT-LM
- Model is downloaded to the app's private storage on first opening the AI Coach
- Existing model files are SHA-256 verified before reuse; new downloads are verified before installation

## Requirements

- JDK 17
- Android SDK 36
- Android Gradle Plugin 8.13.2
- Gradle 8.13
- Kotlin 2.4.21

## Build a debug APK

```bash
gradle --no-daemon :app:assembleDebug
```

Output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## GitHub Actions

Open the Actions tab and run **Build Blitz AI APK** manually. Select the branch you want to build. The workflow uploads the APK as an artifact named `BlitzAI-debug-apk`. The build step retries transient dependency-download failures.

## Model download

The app downloads the official `gemma-4-E2B-it.litertlm` file from the LiteRT Community Hugging Face repository. The model is approximately 2.59 GB; allow enough free storage for the download and model runtime. The first download requires internet. Chat inference is intended to run locally after the model is downloaded.

## Current limitations

Tactics, Statistics, and Tanks are still prototype screens. The app does not connect to Wargaming accounts, read battle replays, or capture the game screen. It does not modify or control the game client. Model performance and device compatibility still need to be tested on the target phone.
