# NOVA AI Mobile

Native Android personal-AI and creative-production workspace built with Kotlin, Jetpack Compose and AndroidX Media3. The long-term product target is an owner-controlled personal AI agent that can converse, research, plan and orchestrate approved tasks, alongside a complete story-to-film, manga and video studio.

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
- Personal AI responses can be transferred directly into Story Studio and converted into editable local scene plans using the selected scene count and character continuity settings.
- A deterministic, unit-tested task policy engine is in place for plan approval, permission grants/revocation, per-action approval, execution state, retry, pause/resume, cancellation and audit records. It is not yet wired to real app tools.
- Compatible cloud AI text generation and model discovery using a user-configured provider.
- Device-local Android text-to-speech and voice-over planning/export.
- Scene media assignment, ordering, duplication, durations and transition pauses.\n- A validated multi-track timeline domain model for independent video, music, voice-over and sound-effect clips, with move, trim, split, speed and gain operations; this model is unit-tested but is not yet wired to a drag-and-drop timeline UI or complete Media3 multitrack export.
- Bounded 50-step scene-edit undo/redo history for text, timing, transitions, media assignment and ordering changes.
- Scene-reel MP4 composition with title cards, dialogue subtitles, music and voice-over gain controls, plus adjustable track-level fade-in/fade-out envelopes.
- Source-decoded audio waveform previews for selected background music and separate voice-over tracks.
- Video trim/export with 90-degree rotation, independent four-edge freeform crop, and centered 9:16, 16:9, 1:1 and 4:5 aspect-ratio presets derived from source dimensions.
- Trim range validation against the source video's duration.
- Versioned ZIP workspace backup/restore, including referenced media, with archive size/path protections and cleanup after failed restores.
- Encrypted provider API-key storage using Android Keystore and AES-GCM.
- Unit tests for core planning, validation, archive safety, merge behavior and AI response limits.

## Current limitations

- AI image-generation code paths require provider compatibility and end-to-end verification before being treated as release-ready. A production text-to-video provider workflow is not yet verified. Do not represent prompts or imported media as generated footage. Any cloud upload or paid usage must be explicitly approved by the owner.
- The current timeline is scene-based with separate video/music/voice-over layer previews. Video scenes can be split at the midpoint into two persistent source-time ranges and both segments are respected during MP4 export. True drag-and-drop multi-track clip placement, free-position razor editing, clip-level speed controls, keyframes and advanced transitions remain future work.
- Per-clip audio automation and target-device waveform/export verification remain outstanding; current fades apply to the complete music and voice-over tracks.
- Video crop supports independent edge insets, centered aspect-ratio presets and a live first-frame crop preview. Target-device crop accuracy still requires Motorola verification.
- The personal assistant currently sends chat requests to one configured OpenAI-compatible endpoint and can export text/code bundles; it does not yet have general app/device control, autonomous multi-step execution, broad built-in knowledge, persistent approved long-term memory, or safe action/tool orchestration.
- Runtime playback/export behavior still needs testing on the target Motorola device and with varied media/provider implementations.
- Signed release APK production is supported by a manual GitHub Actions release job, but requires the app owner's keystore and four repository secrets (`NOVA_RELEASE_KEYSTORE_BASE64`, `NOVA_RELEASE_STORE_PASSWORD`, `NOVA_RELEASE_KEY_ALIAS`, `NOVA_RELEASE_KEY_PASSWORD`). Never commit signing credentials or API keys. Without those owner-supplied secrets, only a debug APK can be produced.\n- A real AI video provider adapter is still not integrated: providers have incompatible request, polling, cancellation and result-download APIs. The tested provider-neutral job lifecycle is ready for an adapter, but cannot generate footage by itself.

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


## Owner-approved personal AI actions

NOVA now has a strict local action allowlist and a JSON task-plan validator. Model-proposed tool IDs must resolve to a registered handler; unknown tools, unexpected arguments, malformed plans, oversized values, and out-of-range scene counts are rejected before execution. The first wired action converts an approved story brief into editable Story Studio scenes.

The action flow is: generate a proposal through the configured provider, review the proposed action, grant the local project-edit permission, separately approve the sensitive scene-creation step, authorize it through `AgentTaskEngine`, and then invoke the registered handler. The action registry does not expose shell execution, arbitrary code execution, publishing, deletion, or unrestricted device control.

This is an initial, deliberately narrow agent capability—not a general-purpose autonomous agent. The task planner currently supports Story Studio scene creation only. Provider calls require the user's existing AI setup and paid-usage permission; no provider is called by the local action handler itself.


## Signed release build

The manual GitHub Actions release job expects these repository Actions secrets:

- `NOVA_RELEASE_KEYSTORE_BASE64`: base64-encoded owner-created Android release keystore.
- `NOVA_RELEASE_STORE_PASSWORD`: keystore password.
- `NOVA_RELEASE_KEY_ALIAS`: signing key alias.
- `NOVA_RELEASE_KEY_PASSWORD`: signing key password.

Run **Actions → Android Build → Run workflow** after adding all four secrets. The release job validates the secrets, creates a temporary keystore file on the runner, builds `:app:assembleRelease`, and uploads `nova-ai-signed-release-apk`. Signing material is not stored in the repository. Do not use a debug key for a public release.
