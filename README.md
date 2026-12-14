# Blitz AI

Android companion app for Tanks Blitz (Lesta Games). The project is built as a native Android application with Kotlin and Jetpack Compose.

## Current build

- Version: 0.3.0
- Six sections: Home, AI Coach, Tactics, Statistics, Tanks, Armor Inspector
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

## Armor Inspector status (experimental branch)

- Interactive OpenGL ES 2.0 3D schematic with finger orbit and selectable hull/turret armor faces.
- The 3D object is a generic schematic, not an extracted model of any named tank. It must not be used as tank-specific geometry.
- Penetration core implements documented Lesta rules for AP/APCR/HEAT/HE: ±5% penetration spread, normalization, two/three-caliber rules, 70° ricochet threshold, screen layers and HEAT air-gap loss.
- The engine is an engineering estimate, not a full server simulation. Exact ray paths, per-plate tank geometry, shell distance falloff and HE splash damage are not yet modeled.
- Tank catalog remains a small seed list; no full 723-tank data import has been verified.

## Current limitations

Tactics, Statistics, and Tanks are still prototype screens. The app does not connect to Wargaming accounts, read battle replays, or capture the game screen. It does not modify or control the game client. Model performance and device compatibility still need to be tested on the target phone.
