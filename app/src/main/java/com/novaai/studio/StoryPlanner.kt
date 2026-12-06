package com.novaai.studio

/**
 * A deterministic, offline story-structure planner. It uses a complete dramatic
 * progression rather than cycling through a five-scene template.
 */
internal data class StorySceneDraft(
    val title: String,
    val visual: String,
    val action: String,
    val dialogue: String
)

internal object StoryPlanner {
    private data class Beat(
        val title: String,
        val visual: String,
        val action: String,
        val dialogue: String
    )

    private val beats = listOf(
        Beat("THE ORDINARY WORLD",
            "Open on the world before the disruption. Establish a memorable visual motif, the lead's routine, and the atmosphere around $IDEA.",
            "Show what the lead wants in everyday life and what is missing. End on a small anomaly that hints at the central problem.",
            "Narrator: Before everything changed, life had a familiar rhythm.\nHero: I thought today would be just like any other day."),
        Beat("THE INCITING INCIDENT",
            "A concrete event connected to $IDEA interrupts the routine. Use a revealing insert, a reaction close-up, then a wider shot showing the consequences.",
            "The incident creates a specific problem that cannot be ignored. Give the lead evidence, a deadline, or a person who needs help.",
            "Hero: That cannot be a coincidence.\nAlly: Whatever it is, it has already started."),
        Beat("THE FIRST CHOICE",
            "Frame the lead at a threshold between safety and uncertainty. Let the key prop or clue remain visible to anchor continuity.",
            "The lead makes an active choice to investigate or act, accepting a personal cost rather than waiting for events to happen.",
            "Hero: If I walk away now, I will never know.\nAlly: Then we go together."),
        Beat("THE NEW WORLD",
            "Reveal a new location, group, or rule tied to $IDEA. Use a moving establishing shot and clear spatial geography.",
            "The lead tests the first plan, meets a useful contact, and learns one rule that changes how the problem must be approached.",
            "Ally: Remember what we learned.\nHero: I understand the rule. I just do not trust it."),
        Beat("THE FIRST SETBACK",
            "Show the plan breaking down through distinct visual actions: a missed signal, a blocked route, or a clue that proves incomplete.",
            "An obstacle defeats the easy solution. The lead loses time or a resource, forcing a revised plan with a visible consequence.",
            "Hero: We are running out of time.\nRival: You should have stopped when you had the chance."),
        Beat("THE ALLIANCE AND COST",
            "Use paired compositions and restrained close-ups to reveal tension between the lead and an ally. Keep wardrobe and props consistent.",
            "The lead earns help by revealing a truth or making a sacrifice. The alliance creates a new opportunity but adds a personal risk.",
            "Ally: I will help, but you have to trust me.\nHero: Then there can be no more secrets."),
        Beat("THE MIDPOINT REVEAL",
            "Stage a major reveal that reinterprets an earlier clue. Echo the opening visual motif, now with a changed meaning.",
            "The lead discovers what is really driving the conflict. The goal changes from simple survival or discovery to a decisive mission.",
            "Hero: We misunderstood the first clue. This is much bigger.\nAlly: So what do we do now?"),
        Beat("THE PRESSURE CLOSES IN",
            "Build a tightening sequence with shorter shot sizes, environmental movement, and a clear sense of time or space closing down.",
            "The opposing force adapts. The lead's earlier choice creates a complication, and an important resource or relationship is threatened.",
            "Rival: Every move you make brings you closer to losing.\nHero: Then I will make the next move count."),
        Beat("THE LOWEST POINT",
            "Hold on the aftermath rather than rushing past it. Show the damaged plan, an empty space, or the missing character/object.",
            "The plan fails at its most important moment. The lead faces the cost, admits a mistake, and identifies what must change internally.",
            "Hero: I thought I could do this alone. I was wrong.\nAlly: It is not too late to choose differently."),
        Beat("THE FINAL PLAN",
            "Return to a location or motif from earlier scenes, now used with a new purpose. Make the geography and objective visually clear.",
            "The lead combines lessons and allies from earlier scenes into a practical final plan. Each character receives a clear role.",
            "Hero: We do not repeat the old plan. We use everything we learned.\nAlly: Then let us finish this."),
        Beat("THE CLIMAX",
            "Deliver the decisive confrontation with readable action, clear cause and effect, and a visual payoff to the central motif.",
            "The lead faces the central opposition and makes the defining choice. Resolve the main external conflict through that choice, not coincidence.",
            "Rival: You cannot change what is coming.\nHero: I can change what I do next."),
        Beat("THE NEW NORMAL",
            "Mirror the opening composition but show what has changed in the world and in the lead. End with a meaningful final image.",
            "Show the consequences, close the emotional arc, and leave only a purposeful sequel question if the story calls for one.",
            "Narrator: The world was not the same, and neither was the one who faced it.\nHero: This is only the beginning.")
    )

    fun create(rawPrompt: String, requestedCount: Int = 20, characterContinuity: String = ""): List<StorySceneDraft> {
        val idea = rawPrompt.trim().removeSuffix(".").ifBlank { "an unexpected adventure" }
        val count = requestedCount.coerceIn(1, 100)
        return (0 until count).map { index ->
            val beatIndex = if (count == 1) 0 else
                ((index.toLong() * (beats.size - 1)) / (count - 1)).toInt().coerceIn(0, beats.lastIndex)
            val beat = beats[beatIndex]
            val chapter = index / beats.size + 1
            val sceneNumber = index + 1
            val nextNumber = (sceneNumber + 1).coerceAtMost(count)
            val chapterLabel = if (count > beats.size) " • PART $chapter" else ""
            StorySceneDraft(
                title = "SCENE $sceneNumber — ${beat.title}$chapterLabel",
                visual = beat.visual.replace("$IDEA", idea) +
                    " Story idea: $idea. " + shotDirectionFor(index) +
                    " Maintain the established character appearance, location geography, props, and visual motif. " +
                    characterContinuity.takeIf { it.isNotBlank() }?.let { "CHARACTER CONTINUITY LOCK: $it " }.orEmpty() +
                    "Scene $sceneNumber of $count.",
                action = beat.action.replace("$IDEA", idea) + " " + continuityHandoffFor(index, count) +
                    if (sceneNumber < count) " The outcome must create a concrete cause for Scene $nextNumber." else " This is the final scene; deliver a satisfying payoff.",
                dialogue = beat.dialogue
            )
        }
    }

    internal fun continuityHandoffFor(sceneIndex: Int, sceneCount: Int): String {
        require(sceneIndex >= 0) { "Scene index cannot be negative." }
        require(sceneCount > 0 && sceneIndex < sceneCount) { "Scene index must be inside the story." }
        return when {
            sceneCount == 1 -> "CONTINUITY HANDOFF: This standalone scene establishes the character, setting, key prop, and visual motif; resolve its immediate beat within this scene."
            sceneIndex == 0 -> "CONTINUITY HANDOFF: Establish a continuity ledger: exact location, time of day, weather, character wardrobe and condition, key props, and screen direction. These become the baseline for the next scene."
            sceneIndex == sceneCount - 1 -> "CONTINUITY HANDOFF: Pay off established props, clues, relationships, and visual motifs. Preserve all accumulated consequences; do not reset injuries, wardrobe, time, or location without showing the change."
            else -> "CONTINUITY HANDOFF: Begin from the previous scene\u2019s exact ending state. Carry forward location and time, weather, wardrobe, injuries, carried props, character positions, screen direction, and unresolved clues. Change any state only when the action visibly explains it; end with a clear state that the next scene can continue."
        }
    }

    internal data class CameraShot(
        val framing: String,
        val lens: String,
        val movement: String,
        val composition: String,
        val storyPurpose: String
    ) {
        fun prompt(): String = "SHOT DESIGN: $framing; $lens lens; $movement; $composition. STORY PURPOSE: $storyPurpose"
    }

    internal fun cameraShotFor(sceneIndex: Int): CameraShot {
        require(sceneIndex >= 0) { "Scene index cannot be negative." }
        return when (sceneIndex % 6) {
            0 -> CameraShot("wide establishing shot", "24mm", "slow controlled push-in", "deep focus with clear foreground, subject, and background layers", "establish geography, scale, and atmosphere")
            1 -> CameraShot("medium two-thirds shot", "35mm", "gentle lateral dolly", "subject placed off-centre with environmental context and clean headroom", "show character interaction with the environment")
            2 -> CameraShot("tight facial close-up", "85mm", "restrained handheld drift", "shallow depth of field with eyes held in sharp focus", "capture a readable emotional reaction")
            3 -> CameraShot("over-the-shoulder composition", "50mm", "deliberate rack focus", "foreground clue leads the eye toward the subject while preserving screen direction", "connect the character to a clue or another person")
            4 -> CameraShot("moving tracking shot", "35mm", "smooth motivated tracking movement", "strong foreground and background separation with readable action axis", "follow movement without losing spatial clarity")
            else -> CameraShot("insert close-up of the important prop or clue", "100mm macro", "slow tilt with a subtle focus pull", "clean isolated detail with no distracting objects", "make a story-critical object or clue legible")
        }
    }

    internal fun shotDirectionFor(sceneIndex: Int): String = cameraShotFor(sceneIndex).prompt()

    private const val IDEA = "$" + "IDEA"
}
