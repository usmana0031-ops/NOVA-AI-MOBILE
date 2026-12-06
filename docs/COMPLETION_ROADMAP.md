# NOVA AI — Completion Target and Engineering Roadmap

## Product target

Deliver a stable, native Android filmmaking workspace for the app owner's Motorola Edge Plus, with a polished and accessible UI, reliable offline project editing, optional owner-approved cloud AI, and honest capability boundaries. The app must not label imported footage as AI-generated or imply that an unavailable provider/model is working.

A 10/10 release means every shipped control works, failures are recoverable, privacy/cost boundaries are explicit, and the release passes the acceptance gates below. It does not mean unlimited free cloud generation or guaranteed identity-consistent generative video.

## Non-negotiable product principles

- Native Android; no WebView-based replacement.
- Offline-first for project creation, editing, local media, voice features supported by Android, and workspace backup/restore.
- Cloud AI is optional, provider-configured, owner-approved, and clearly marked as potentially chargeable.
- No API keys, signing keys, passwords, or private media committed to Git.
- Never claim AI video generation, arbitrary code execution, or remote builds unless the complete real integration is present and tested.
- Preserve existing working features and migrate data safely.

## Work phases and acceptance gates

### Phase 0 — Baseline and safety
- Preserve the existing `main` branch; work on `nova-ai-completion`.
- Reconcile README, source, build workflow, and actual capability claims.
- Confirm package identity, SDK levels, dependency versions, permissions, backup behavior, and CI reproducibility.
- Acceptance: clean CI build and all existing tests pass; no secrets in tracked files.

### Phase 1 — Architecture and reliability
- Split the oversized activity into feature screens/components and state holders without changing user data formats.
- Add lifecycle-safe asynchronous work, loading/error/empty states, cancellation, and recoverable media/export failures.
- Add UI/instrumentation tests for navigation and critical workflows.
- Acceptance: no main-thread media/network work; rotation/process recreation does not silently lose saved projects; core flows are test-covered.

### Phase 2 — Story and character workflow
- Complete story-to-script, scene planning, dialogue, shot list, and editable scene ordering.
- Add character reference management, per-scene character assignment, reusable visual descriptions, and continuity warnings.
- Clearly distinguish prompt-based continuity assistance from guaranteed visual identity.
- Acceptance: a sample short film can be planned, saved, reopened, and exported as a scene plan entirely offline.

### Phase 3 — AI provider integration
- Implement provider capability discovery and explicit model selection/fallback based on supported task, availability, and cost.
- Support image generation/editing only through a configured compatible provider; add request timeout, retry/backoff, response validation, cancellation, and upload/usage consent.
- Add real text-to-video integration only where a compatible provider is configured; show provider/model/status and never substitute a still image while claiming video.
- Acceptance: integration tests with mocked providers pass; live provider smoke tests are opt-in and clearly disclose possible charges.

### Phase 4 — Professional editor
- Retain the current scene-reel workflow and add true clip-level multi-track timeline, drag/reorder, split, trim handles, snapping, audio waveform/levels, fades, aspect-ratio presets, preview, and undo/redo.
- Add transitions/effects only where the export pipeline can render them correctly.
- Keep export progress, cancellation, validation, and output recovery robust.
- Acceptance: a mixed video/image/audio project previews and exports correctly at supported settings; output is playable and validated on device.

### Phase 5 — Voice and audio
- Improve voice assignment, narration preview, per-scene audio, music/SFX placement, gain, fades, and synchronization.
- Make unavailable TTS voices/languages explicit.
- Acceptance: exported narration/music mix is synchronized, audible, and does not clip on test fixtures.

### Phase 6 — Workspace, privacy, and owner controls
- Verify versioned backup/restore, merge conflict behavior, archive path/size defenses, and media integrity.
- Review Android Auto Backup and encrypted credential restore semantics; never export provider secrets in plain text.
- Add clear cloud consent, provider credential management, data deletion, and storage usage information.
- Acceptance: backup round-trip and interrupted-restore tests pass; secrets are not present in archives/logs.

### Phase 7 — Build and release
- Make CI reproducible from a clean checkout; include unit tests, lint/static checks, APK build, and artifact retention.
- Add release signing through owner-provided GitHub secrets only; never request or commit signing material in chat/repository.
- Test on Motorola Edge Plus plus emulator/API matrix, low-storage, large media, no-network, and permission-denial cases.
- Acceptance: signed release APK installs/upgrades, launches, edits, saves, restores, previews, and exports on the target phone without critical defects.

## Definition of done

The project is complete only when:
1. All navigation destinations and visible controls have a real action or are explicitly disabled with an explanation.
2. All core offline workflows work without network access.
3. AI features show the real provider/model and truthful status; cloud and paid usage require explicit owner approval.
4. Project data survives app restart and backup/restore.
5. Video/audio exports pass automated validation and target-device playback checks.
6. No critical/high security or data-loss defects remain.
7. CI is green from a clean checkout and a release APK is signed using owner-controlled secrets.
8. README and in-app help accurately describe what works and what does not.

## Current known gaps from the source audit

- True drag-and-drop multi-track placement, clip-level keyframe/speed controls, and live crop preview. Midpoint video splitting is implemented with persistent source ranges and export integration.
- Source-decoded audio waveform previews for background music and voice-over, plus adjustable export-level fade-in/fade-out envelopes; per-clip audio automation and on-device waveform/export verification remain outstanding.
- Live crop preview; aspect-ratio presets are now implemented for trim exports.
- Integrated AI image/video generation providers are not yet complete; verify any partial UI/API code before describing these capabilities as shipped.
- Remote build execution and arbitrary code execution are not implemented.
- Target-device playback/export and signed release validation remain outstanding.
- README build instructions must match the actual CI/tooling setup; no Gradle wrapper is currently tracked.
