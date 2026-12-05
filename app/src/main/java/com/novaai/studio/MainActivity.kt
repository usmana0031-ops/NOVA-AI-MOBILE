package com.novaai.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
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

@Composable
private fun NovaAiApp() {
    var prompt by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf("Story Studio") }
    val bg = Color(0xFF080B14)
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF67E8F9),
        secondary = Color(0xFFA78BFA),
        background = bg,
        surface = Color(0xFF141A29)
    )) {
        Surface(Modifier.fillMaxSize(), color = bg) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Text("NOVA AI", color = Color(0xFF67E8F9), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Your creative AI studio", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text("Plan • Create • Direct • Edit", color = Color.LightGray)
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("Story Studio", "Characters", "Voice", "Owner").forEach { tab ->
                            FilterChip(selected = selected == tab, onClick = { selected = tab }, label = { Text(tab) })
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)), shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("STORY STUDIO", color = Color(0xFF67E8F9), fontWeight = FontWeight.Bold)
                            Text("Turn an idea into a movie plan", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            OutlinedTextField(
                                value = prompt,
                                onValueChange = { prompt = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Describe your story idea") },
                                minLines = 3
                            )
                            Button(onClick = { }, modifier = Modifier.fillMaxWidth()) {
                                Text("Build story plan")
                            }
                            Text("Story generation engine will be connected in the next milestone.", color = Color.LightGray, fontSize = 12.sp)
                        }
                    }
                }
                item {
                    Text(selected, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    val details = when (selected) {
                        "Characters" -> "Character profiles • visual consistency • voice casting"
                        "Voice" -> "Speech input • spoken replies • character voices"
                        "Owner" -> "Model selection • privacy • paid-service approval • stop controls"
                        else -> "Script • scenes • dialogue • shot list"
                    }
                    Text(details, color = Color.LightGray)
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF141A29))) {
                        Column(Modifier.padding(16.dp)) {
                            Text("OWNER-FIRST • FREE-FIRST", color = Color(0xFFA78BFA), fontWeight = FontWeight.Bold)
                            Text("No paid provider will be activated without your approval. Real video generation depends on device or provider capability and available quotas.", color = Color.LightGray)
                        }
                    }
                }
            }
        }
    }
}
