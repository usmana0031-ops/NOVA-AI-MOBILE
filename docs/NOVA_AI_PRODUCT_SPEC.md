# NOVA AI — Product Vision and Capability Contract

## Product definition

NOVA AI is an owner-controlled personal AI agent and creative studio for Android. It is not merely a video editor or a chat screen. The owner should be able to talk to NOVA, give it a title, story, goal or task, review its proposed plan, approve the steps, and receive a finished result where the required capabilities and providers are available.

## 1. Personal AI companion

- Text and voice conversation, with natural language support for Urdu, Roman Urdu and English where the selected model supports those languages.
- Conversation continuity and owner-approved memory for preferences, recurring projects, character bibles and working context.
- Memory must be inspectable, editable and removable by the owner. Never silently train a model on private data.
- Clear status for offline mode, connected model, provider, limits, errors and whether an answer is model-generated or locally generated.
- The assistant must be honest about what it did, what it could not do, and what remains to be approved.

## 2. Task planning and execution

- Convert a natural-language request into a visible plan with steps, expected outputs, required permissions and estimated provider/cost needs when known.
- Register capabilities as tools with explicit input/output schemas; the agent may only invoke registered tools.
- Support progress, cancellation, retry, checkpoints, results and rollback for reversible actions.
- Never claim an action succeeded until the tool confirms it.
- No unrestricted shell, arbitrary code execution, silent app control or unrestricted file access.
- External sharing, publishing, purchases, paid API use, destructive changes and sensitive file operations require explicit owner approval at the point of action.

## 3. Story-to-film pipeline

Given only a title or rough story, NOVA should:
1. Produce a synopsis, genre, logline and target runtime.
2. Create a complete screenplay with scenes, dialogue, character motivations and story continuity.
3. Create a production bible: characters, visual references, locations, props, wardrobe, art direction and sound direction.
4. Break the screenplay into numbered scenes and shots with camera framing, movement, lighting and duration.
5. Present an editable plan and ask the owner to approve or revise it before costly generation.
6. Generate scene visuals using an actually configured image/video provider; preserve character references where supported.
7. Generate narration, character dialogue, music and sound effects through available local or approved providers.
8. Assemble, preview, edit and export a complete video with subtitles, transitions, audio mix and aspect-ratio options.
9. Save the project and permitted local assets so it can be reopened and revised.

A still image, storyboard prompt, imported clip or placeholder must never be described as generated video.

## 4. Manga and animation studio

- Character sheets, expression/pose references, panel layouts, page composition, dialogue/lettering and chapter continuity.
- Consistent character bibles and reference images across panels and scenes.
- Storyboard-to-animatic and manga-to-video workflows where providers and local processing support them.
- Distinguish generated artwork, imported references and manually edited assets.

## 5. AI model and provider layer

- Provider adapters for text, image, video, speech-to-text, text-to-speech and sound generation.
- Capability discovery and model selection by task, output format, availability, quality, latency and price where data is supplied.
- Free/local-first defaults; cloud services optional.
- Before any paid call or private-media upload, show provider/model, what data will be sent, and cost information when available, then obtain approval.
- Never assume that an OpenAI-compatible chat endpoint also supports image or video generation.

## 6. Professional editor

- True multi-track timeline for video, image, voice, music, SFX, captions and overlays.
- Clip placement, drag/reorder, trim, split, ripple behavior, snapping, undo/redo and persistent project state.
- Preview and export must use the same timeline timing and effects.
- Per-clip audio gain/fades, transitions, supported visual effects, subtitles and validated MP4 export.
- Show progress, allow cancellation and preserve recoverable outputs on failure.

## 7. Owner control and privacy

- Owner is the final authority. Provide global stop/cancel, tool permissions, cloud/paid approval, data controls and activity history.
- Default-deny external, paid, destructive and sensitive actions.
- No API keys, private media or signing secrets in source control or plain-text exports.
- Keep local projects usable offline; clearly identify any feature that requires network or a provider.

## 8. Release acceptance

NOVA is not 10/10 or complete until:
- Story-to-screenplay-to-shot-list-to-approved-media-to-export works end-to-end on a real project.
- At least one supported real image provider and one supported real video provider pass documented smoke tests, or unsupported capabilities are clearly marked unavailable.
- Voice, subtitles, audio mix and editor timeline are validated in exported media.
- Agent tools enforce owner permissions and can be stopped safely.
- Memory controls, backup/restore and privacy behavior pass tests.
- CI is green and the signed release APK is installed and tested on the target Motorola Edge Plus.
