# NOVA AI Mobile

Native Android filmmaking and video-editing workspace built with Kotlin, Jetpack Compose and AndroidX Media3.

## Project status

This repository is an actively developed Android application. A successful GitHub Actions debug build verifies compilation and JVM unit tests; it does **not** replace real-device testing or mean every planned professional editor feature is complete.

- Application ID: `com.novaai.studio`
- Current app version: `0.2.0` (versionCode 2)
- Minimum Android: API 26 (Android 8.0)
- Compile / target SDK: 35
- Java / Kotlin target: 17
- UI: Jetpack Compose
- Media export: AndroidX Media3 Transformer

## Implemented capabilities

- Local story and scene planning, character profiles and continuity prompts.
- Compatible cloud AI text generation and model discovery using a user-configured provider.
- Device-local Android text-to-speech and voice-over planning/export.
- Scene media assignment, ordering, duplication, durations and transition pauses.
- Bounded 50-step scene-edit undo/redo history for text, timing, transitions, media assignment and ordering changes.
- Scene-reel MP4 composition with title cards, dialogue subtitles, music and voice-over gain controls, plus adjustable track-level fade-in/fade-out envelopes.
- Source-decoded audio waveform previews for selected background music and separate voice-over tracks.
- Video trim/export with 90-degree rotation, independent four-edge freeform crop, and centered 9:16, 16:9, 1:1 and 4:5 aspect-ratio presets derived from source dimensions.
- Trim range validation against the source video's duration.
- Versioned ZIP workspace backup/restore, including referenced media, with archive size/path protections and cleanup after failed restores.
- Encrypted provider API-key storage using Android Keystore and AES-GCM.
- Unit tests for core planning, validation, archive safety, merge behavior and AI response limits.

## Current limitations

- AI image and AI video generation providers are not yet integrated. The app must not represent text prompts or imported media as generated footage. A provider must be selected/configured and any cloud upload/paid usage must be explicitly approved by the owner.
- The current timeline is scene-based with separate video/music/voice-over layer previews. Video scenes can be split at the midpoint into two persistent source-time ranges and both segments are respected during MP4 export. True drag-and-drop multi-track clip placement, free-position razor editing, clip-level speed controls, keyframes and advanced transitions remain future work.
- Per-clip audio automation and target-device waveform/export verification remain outstanding; current fades apply to the complete music and voice-over tracks.
- Video crop supports independent edge insets and centered aspect-ratio presets; a live crop preview is not yet implemented.
- Runtime playback/export behavior still needs testing on the target Motorola device and with varied media/provider implementations.
- A signed release APK requires a release keystore supplied and authorized by the app owner. Never commit signing credentials or API keys. The repository workflow currently produces a debug APK only.

## Build locally

Requirements: Android Studio or command-line Android SDK, JDK 17, and Android SDK Platform 35.

```bash
git clone https://github.com/usmana0031-ops/NOVA-AI-MOBILE.git
cd NOVA-AI-MOBILE
gradle --no-daemon :app:testDebugUnitTest
gradle --no-daemon :app:assembleDebug
```

This repository does not currently track the Gradle Wrapper (`gradlew`, `gradlew.bat`, or `gradle/wrapper/gradle-wrapper.jar`). Install Gradle 8.9 locally before running these commands. GitHub Actions installs Gradle 8.9 through `gradle/actions/setup-gradle`.

The debug APK is generated at:

```
app/build/outputs/apk/debug/app-debug.apk
```

## GitHub Actions

The repository workflow runs JVM unit tests, builds the debug APK, and uploads an artifact named `nova-ai-debug-apk`. Open the Actions tab, select a successful run, and download that artifact.

## Security and privacy notes

- No provider API key is bundled in the source code.
- Provider credentials are stored encrypted with a device-local Android Keystore key.
- Cloud AI requests require the user to configure a compatible provider and explicitly enable cloud requests in the app's Owner controls.
- Provider usage may incur charges according to the provider's pricing; review those terms before enabling cloud generation.
- Workspace archives contain project metadata and referenced media. Store and share backup ZIP files as private project data.
