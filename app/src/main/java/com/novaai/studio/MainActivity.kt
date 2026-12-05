package com.novaai.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NovaAiApp() }
    }
}

private data class ScenePlan(val title: String, val visual: String, val action: String, val dialogue: String)

@Composable
private fun NovaAiApp() {
    var prompt by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf("Story Studio") }
    var plan by remember { mutableStateOf<List<ScenePlan>>(emptyList()) }
    var heroName by rememberSaveable { mutableStateOf("") }
    var heroDescription by rememberSaveable { mutableStateOf("") }
    var savedCharacter by rememberSaveable { mutableStateOf("") }
    var allowPaid by rememberSaveable { mutableStateOf(false) }
    var autoModel by rememberSaveable { mutableStateOf(true) }
    val bg = Color(0xFF080B14)
    val cyan = Color(0xFF67E8F9)
    val muted = Color(0xFFB8C2D6)

    MaterialTheme(colorScheme = darkColorScheme(primary = cyan, secondary = Color(0xFFA78BFA), background = bg, surface = Color(0xFF141A29))) {
        Surface(Modifier.fillMaxSize(), color = bg) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Text("NOVA AI", color = cyan, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Your creative AI studio", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                    Text("Plan • Create • Direct • Edit", color = muted)
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("Story Studio", "Characters", "Voice", "Owner").forEach { tab ->
                            FilterChip(
                                selected = selected == tab,
                                onClick = { selected = tab },
                                label = { Text(tab, fontSize = 11.sp) }
                            )
                        }
                    }
                }
                when (selected) {
                    "Story Studio" -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)), shape = RoundedCornerShape(22.dp)) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                                    Text("STORY STUDIO", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Turn an idea into a movie plan", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    OutlinedTextField(
                                        value = prompt,
                                        onValueChange = { prompt = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text("Describe your story idea") },
                                        placeholder = { Text("Example: A young inventor discovers a hidden city...") },
                                        minLines = 3
                                    )
                                    Button(
                                        onClick = { plan = createLocalPlan(prompt) },
                                        enabled = prompt.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("Build story plan") }
                                    Text("This first planner works on-device using a built-in story template. It is not yet connected to a cloud AI model.", color = muted, fontSize = 12.sp)
                                }
                            }
                        }
                        if (plan.isNotEmpty()) {
                            item {
                                Text("YOUR STORY PLAN", color = cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                Text("Based on: ${prompt.trim()}", color = muted, fontSize = 13.sp)
                            }
                            items(plan) { scene ->
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF141A29)), shape = RoundedCornerShape(16.dp)) {
                                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(scene.title, color = cyan, fontWeight = FontWeight.Bold)
                                        Text("VISUAL", color = Color(0xFFA78BFA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Text(scene.visual, color = Color.White)
                                        Text("ACTION", color = Color(0xFFA78BFA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Text(scene.action, color = Color.White)
                                        Text("DIALOGUE", color = Color(0xFFA78BFA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Text(scene.dialogue, color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                    "Characters" -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)), shape = RoundedCornerShape(20.dp)) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("CHARACTER WORKSHOP", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Create a character profile", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    OutlinedTextField(value = heroName, onValueChange = { heroName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Character name") }, singleLine = true)
                                    OutlinedTextField(value = heroDescription, onValueChange = { heroDescription = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Appearance and personality") }, minLines = 3)
                                    Button(onClick = { if (heroName.isNotBlank() && heroDescription.isNotBlank()) savedCharacter = "${heroName.trim()} — ${heroDescription.trim()}" }, enabled = heroName.isNotBlank() && heroDescription.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Save character profile") }
                                }
                            }
                        }
                        if (savedCharacter.isNotBlank()) item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF141A29))) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("SAVED CHARACTER", color = cyan, fontWeight = FontWeight.Bold)
                                    Text(savedCharacter, color = Color.White)
                                }
                            }
                        }
                        item { Text("Note: image-based face and outfit consistency will be added with the visual generation engine.", color = muted, fontSize = 12.sp) }
                    }
                    "Voice" -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A))) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                    Text("VOICE STUDIO", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Speech and character voices", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    Text("Voice recording, speech recognition, selectable male/female voices and spoken replies are planned for a later milestone. No microphone is being used in this version.", color = muted)
                                    Text("Status: voice engine not connected yet", color = Color(0xFFFFD166), fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    else -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A))) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("OWNER CONTROL CENTER", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("You stay in control", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column(Modifier.weight(1f)) {
                                            Text("Automatic model selection", color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("Choose from connected models automatically", color = muted, fontSize = 12.sp)
                                        }
                                        Switch(checked = autoModel, onCheckedChange = { autoModel = it })
                                    }
                                    Divider(color = Color(0xFF344158))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column(Modifier.weight(1f)) {
                                            Text("Allow paid services", color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("OFF means no paid service is authorized by this setting", color = muted, fontSize = 12.sp)
                                        }
                                        Switch(checked = allowPaid, onCheckedChange = { allowPaid = it })
                                    }
                                    Text(if (allowPaid) "Paid-service permission is enabled in this local demo setting. No provider is connected or charged." else "Paid services are disabled. No provider is connected or charged.", color = if (allowPaid) Color(0xFFFFD166) else Color(0xFF86EFAC), fontSize = 12.sp)
                                    Text("These settings are currently stored for this app session/device UI only; secure account-level owner authentication is not implemented yet.", color = muted, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF141A29))) {
                        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("FREE-FIRST • OWNER-FIRST", color = Color(0xFFA78BFA), fontWeight = FontWeight.Bold)
                            Text("No AI provider or paid API is connected in this build. Realistic video generation needs a compatible model and enough device or cloud computing resources.", color = muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

private fun createLocalPlan(rawPrompt: String): List<ScenePlan> {
    val idea = rawPrompt.trim().removeSuffix(".")
    return listOf(
        ScenePlan("SCENE 1 — THE OPENING", "A cinematic wide shot introduces the world and the main character connected to: $idea.", "Show the character's normal life and hint that something unusual is about to happen.", "Narrator: Every great journey begins with a moment that changes everything."),
        ScenePlan("SCENE 2 — THE DISCOVERY", "A closer shot reveals a clue, challenge, or unexpected event tied to the story idea.", "The main character discovers the central problem and decides to investigate.", "Hero: I don't know where this will lead, but I need to find out."),
        ScenePlan("SCENE 3 — THE CONFLICT", "Lighting becomes more dramatic as an obstacle or rival enters the scene.", "The character faces a setback and must make a difficult choice.", "Rival: You should have stayed out of this.\nHero: It's too late to turn back."),
        ScenePlan("SCENE 4 — THE TURNING POINT", "A dynamic sequence builds toward the biggest decision, with close-ups and a rising score.", "The hero uses a new insight or unexpected help to overcome the obstacle.", "Hero: This ends now. I choose what happens next."),
        ScenePlan("SCENE 5 — THE RESOLUTION", "A calm cinematic closing shot shows the result and leaves room for a sequel.", "Resolve the main conflict and finish with a memorable final image.", "Narrator: And that was only the beginning.")
    )
}
