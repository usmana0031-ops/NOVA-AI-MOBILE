# NOVA AI — Completion Target and Engineering Roadmap

## Product target

Deliver NOVA AI as an owner-controlled personal AI agent and creative-production studio for the app owner's Motorola Edge Plus. It must converse naturally, understand a title or story, create a complete screenplay and production plan, and—after the owner's approval—coordinate available image, video, voice, sound, manga, editing and export tools. It must also help with research, writing, coding and other supported tasks through a permissioned tool system. Offline-first functions remain available without network; cloud models are optional and require explicit owner approval. Never imply that an unavailable provider/model, unsupported action or unverified generation is working.

A 10/10 release means every shipped control works, failures are recoverable, privacy/cost boundaries are explicit, and the release passes the acceptance gates below. It does not mean unlimited free cloud generation or guaranteed identity-consistent generative video.

## Non-negotiable product principles

- Native Android; no WebView-based replacement.
- Offline-first for project creation, local planning, editing, local media, supported Android voice features, conversation history and workspace backup/restore.
- Cloud AI is optional, provider-configured, owner-approved, and clearly marked as potentially chargeable.
- No API keys, signing keys, passwords, or private media committed to Git.
- Never claim AI video generation, autonomous task execution, arbitrary code execution, cross-app/device control, self-learning model updates, or remote builds unless the complete real integration is present and tested.
- Preserve existing working features and migrate data safely.

## Work phases and acceptance gates

### Phase 0 — Baseline and safety
- Preserve the existing `main` branch; work on `nova-ai-completion`.
- Reconcile README, source, build workflow, and actual capability claims.
- Confirm package identity, SDK levels, dependency versions, permissions, backup behavior, and CI reproducibility.
- Acceptance: clean CI build and all existing tests pass; no secrets in tracked files.

### Phase 1 — Personal AI agent foundation
- Add a deterministic owner-gated task state engine with plan approval, permission grants/revocation, per-action approval, one-step authorization, success/failure recording, retry, pause/resume, cancellation and audit history. This policy core is implemented with JVM tests; it is not yet connected to real registered tools or the Personal AI UI.
- Continue replacing the single chat-only assistant flow with a modular agent core: conversation, task planner, capability registry, tool router and execution controller.
- Add owner-defined permission tiers: local/read-only, create/edit project, external network, publish/share, destructive action and paid usage. Require a fresh confirmation for sensitive, external, paid or irreversible actions.
- Add explicit task plans with preview/approval, progress, per-step results, retry, stop and rollback where possible. Never claim a task is complete until its tool reports success.
- Add user-approved memory: retain selected preferences/project context, allow review/edit/forget controls, and do not silently train or modify the underlying model.
- Acceptance: a mocked multi-step task can be planned, approved, cancelled, audited and safely resumed; blocked actions cannot bypass owner policy.

### Phase 2 — Architecture and reliability
- Split the oversized activity into feature screens/components and state holders without changing user data formats.
- Add lifecycle-safe asynchronous work, loading/error/empty states, cancellation, and recoverable media/export failures.
- Add UI/instrumentation tests for navigation and critical workflows.
- Acceptance: no main-thread media/network work; rotation/process recreation does not silently lose saved projects; core flows are test-covered.

### Phase 3 — Story and character workflow
- Complete story-to-script, scene planning, dialogue, shot list, and editable scene ordering.
- Add character reference management, per-scene character assignment, reusable visual descriptions, and continuity warnings.
- Clearly distinguish prompt-based continuity assistance from guaranteed visual identity.
- Acceptance: a sample short film can be planned, saved, reopened, and exported as a scene plan entirely offline.

### Phase 4 — AI model and media provider integration
- Implement provider capability discovery and explicit model selection/fallback based on supported task, availability, and cost.
- Support image generation/editing only through a configured compatible provider; add request timeout, retry/backoff, response validation, cancellation, and upload/usage consent.
- Add real text-to-video integration only where a compatible provider is configured; show provider/model/status and never substitute a still image while claiming video.
- Acceptance: integration tests with mocked providers pass; live provider smoke tests are opt-in and clearly disclose possible charges.

### Phase 5 — Professional editor
- Retain the current scene-reel workflow and add true clip-level multi-track timeline, drag/reorder, split, trim handles, snapping, audio waveform/levels, fades, aspect-ratio presets, preview, and undo/redo.
- Add transitions/effects only where the export pipeline can render them correctly.
- Keep export progress, cancellation, validation, and output recovery robust.
- Acceptance: a mixed video/image/audio project previews and exports correctly at supported settings; output is playable and validated on device.

### Phase 6 — Voice, audio and manga studio
- Improve voice assignment, narration preview, per-scene audio, music/SFX placement, gain, fades, and synchronization.
- Make unavailable TTS voices/languages explicit.
- Acceptance: exported narration/music mix is synchronized, audible, and does not clip on test fixtures.

### Phase 7 — Workspace, privacy, and owner controls
- Verify versioned backup/restore, merge conflict behavior, archive path/size defenses, and media integrity.
- Review Android Auto Backup and encrypted credential restore semantics; never export provider secrets in plain text.
- Add clear cloud consent, provider credential management, data deletion, and storage usage information.
- Acceptance: backup round-trip and interrupted-restore tests pass; secrets are not present in archives/logs.

### Phase 8 — Build and release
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

- True drag-and-drop multi-track placement and clip-level keyframe/speed controls remain outstanding. Midpoint video splitting is implemented with persistent source ranges and export integration.
- Source-decoded audio waveform previews for background music and voice-over, plus adjustable export-level fade-in/fade-out envelopes; per-clip audio automation and on-device waveform/export verification remain outstanding.
- Live crop preview and aspect-ratio presets are implemented in source; Motorola device verification remains outstanding.
- End-to-end AI image generation, text-to-video generation, manga panel/sequence generation and multi-provider capability discovery need implementation and live smoke tests. Do not label partially implemented provider UI as a completed feature.
- The Personal AI tab remains provider-backed chat and text/code export, and can now convert an assistant response into an editable local scene plan in Story Studio. The deterministic permission/state engine has unit tests, but the real model-generated task planner, registered tool adapters, general execution UI, broad task execution and owner-approved persistent memory are not yet integrated.
- Remote build execution and arbitrary code execution are not implemented.
- Target-device playback/export and signed release validation remain outstanding.
- README build instructions must match the actual CI/tooling setup; no Gradle wrapper is currently tracked.


## Verified gap-closure queue — 2026-12-08

This queue is intentionally ordered to close existing partial work before adding unrelated features. A checkbox may be marked complete only after implementation and its stated verification.

### A. Existing integration and reliability
- [ ] Resolve Android emulator instrumentation job stability; retain the successful JVM-test and debug-APK jobs as separate gates.
- [ ] Expand instrumentation beyond launch smoke coverage to navigation, media permission/import, and critical screen state.
- [ ] Reconcile this roadmap, README, and in-app labels against source behavior; do not describe model-only capabilities as shipped UI.
- [ ] Add a reproducible Gradle Wrapper or document and validate the exact supported local build path.

### B. Editor workflow completion
- [ ] Complete true clip-level video timeline placement, drag/reorder, trim handles, split-at-playhead, snapping, and safe clip bounds.
- [ ] Integrate timeline model/history with the actual editing state, or remove unused duplicate abstractions where an equivalent scene/audio history is authoritative.
- [ ] Replace black pause-frame placeholders for named transitions with real rendered transitions; until then label them as pauses, not transitions.
- [ ] Ensure preview timing and export timing use the same project timeline and effects.
- [ ] Add export progress, cancellation, temporary-file cleanup, output validation, and failure recovery tests.
- [ ] Verify mixed video/image/audio output on emulator and Motorola Edge Plus.

### C. AI and agent workflow completion
- [ ] Verify image-generation UI end-to-end with mocked provider tests, bounded responses, timeout/cancellation, and truthful capability errors.
- [ ] Verify Runway submission/status/cancel/download with mocked HTTP tests; live generation remains opt-in and may incur charges.
- [ ] Add capability discovery for configured providers; do not assume a chat endpoint supports image or video.
- [ ] Connect additional local agent tools only when each tool has real behavior, scoped permissions, tests, and owner approval.
- [ ] Persist task history and safely recover/cancel interrupted tasks.
- [ ] Clearly mark unsupported manga generation, cross-app control, remote builds, and general autonomous execution as unavailable.

### D. Workspace, privacy, and release acceptance
- [ ] Complete backup/restore round-trip and interrupted-restore tests with media integrity checks.
- [ ] Verify credentials never enter workspace archives, logs, or exported text bundles.
- [ ] Add lint/static analysis and a supported Android emulator/API test matrix.
- [ ] Complete owner-controlled signed release setup and install/upgrade verification.
- [ ] Perform target-device Motorola Edge Plus permission, offline, playback, editing, backup, and export checks.

### Current verified checkpoint
- Commit `3f9f0a8235ded9df19269a7a41e5ada19ecf3873`: audio clip dragging now uses the shared grid/playhead/clip-boundary snapping model.
- CI run `48003185596`: JVM unit tests and debug APK build passed; APK artifact uploaded. Emulator instrumentation was still running at the time of this checkpoint and is not counted as passed.
- PR #5 remains open and unmerged. No Motorola device test or live paid-provider generation is claimed.

## Personal AI action execution — initial milestone

- [x] Strict JSON task-plan parser with version, step-count, identifier, argument, and size validation
- [x] Local allowlist registry; unknown model-proposed tools fail closed
- [x] Registered Story Studio scene-creation handler
- [x] Explicit plan permission approval and separate sensitive-action approval
- [x] Execute only after the policy engine marks the step RUNNING
- [x] Unit coverage for unknown tools, malformed plans, argument validation, authorization, and successful handler invocation
- [ ] Expand registry only when each new capability has a real implementation and tests
- [ ] Add persistent task history and recovery across process restarts
- [ ] Add more local tools (media organization, project export) with granular permission scopes
- [ ] Add provider-backed image/video/audio tools with cost estimates and explicit per-operation consent
- [ ] General task execution across Android apps remains unsupported
