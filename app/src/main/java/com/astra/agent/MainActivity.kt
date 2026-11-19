package com.astra.agent

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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

private val Blue = Color(0xFF007BFF)
private val Navy = Color(0xFF0A254A)
private val Ice = Color(0xFFDCEBFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AstraApp() }
    }
}

@Composable
fun AstraApp() {
    var selected by remember { mutableStateOf(0) }
    var dark by remember { mutableStateOf(false) }
    val names = listOf("Home", "Tasks", "Memory", "Tools", "Settings")
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary=Blue) else lightColorScheme(primary=Blue)) {
        Scaffold(bottomBar = {
            NavigationBar {
                names.forEachIndexed { i, name ->
                    NavigationBarItem(selected=i==selected, onClick={selected=i}, icon={Text(listOf("⌂","▤","◉","⚙","☰")[i])}, label={Text(name)})
                }
            }
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).background(if(dark) Color(0xFF071426) else Color(0xFFF5F8FF))) {
                when(selected) {
                    0 -> Home(dark)
                    1 -> Placeholder("Task Center", "Your tasks and progress will appear here.")
                    2 -> Placeholder("Memory Center", "Your editable memories and project context.")
                    3 -> Placeholder("Tools", "Tools will be connected in later stages.")
                    else -> SettingsScreen(dark, { dark = it })
                }
            }
        }
    }
}

@Composable
fun Home(dark:Boolean) {
    Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
            Column { Text("AD ASTRA", color=Blue, fontWeight=FontWeight.Bold, letterSpacing=2.sp); Text("Your personal AI", color=if(dark) Color.White else Navy) }
            Spacer(Modifier.weight(1f)); Text("● ONLINE", color=Blue, fontSize=12.sp)
        }
        Spacer(Modifier.height(35.dp))
        Box(Modifier.size(190.dp).background(Brush.radialGradient(listOf(Color(0xFF66B2FF), Blue, Navy)), CircleShape), contentAlignment=Alignment.Center) {
            Box(Modifier.size(120.dp).background(Brush.radialGradient(listOf(Color.White, Ice, Blue)), CircleShape))
        }
        Spacer(Modifier.height(25.dp))
        Text("Hello. I'm Astra.", fontSize=26.sp, fontWeight=FontWeight.Bold, color=if(dark) Color.White else Navy)
        Text("What can I help you with?", color=if(dark) Ice else Color.Gray)
        Spacer(Modifier.height(18.dp))
        Button(onClick={}, modifier=Modifier.fillMaxWidth().height(56.dp), shape=RoundedCornerShape(18.dp)) { Text("🎙  Talk to Astra", fontSize=17.sp) }
        Spacer(Modifier.height(24.dp))
        Text("QUICK ACTIONS", modifier=Modifier.align(Alignment.Start), color=Blue, fontWeight=FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            QuickCard("Research","Explore the web", Modifier.weight(1f))
            QuickCard("Build","Create a project", Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            QuickCard("My Files","Your workspace", Modifier.weight(1f))
            QuickCard("Activity","Task history", Modifier.weight(1f))
        }
        Spacer(Modifier.height(25.dp))
        Card(Modifier.fillMaxWidth(), colors=CardDefaults.cardColors(containerColor=if(dark) Navy else Color.White)) {
            Column(Modifier.padding(16.dp)) { Text("ACTIVE TASK", color=Blue, fontWeight=FontWeight.Bold); Spacer(Modifier.height(5.dp)); Text("No active tasks yet.") }
        }
    }
}
@Composable
fun QuickCard(title:String, sub:String, modifier:Modifier=Modifier) {
    Card(modifier.height(100.dp), shape=RoundedCornerShape(18.dp), colors=CardDefaults.cardColors(containerColor=Ice)) {
        Column(Modifier.padding(14.dp), verticalArrangement=Arrangement.Center) { Text(title, fontWeight=FontWeight.Bold, color=Navy); Text(sub, color=Navy, fontSize=12.sp) }
    }
}
@Composable
fun Placeholder(title:String, desc:String) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement=Arrangement.Center, horizontalAlignment=Alignment.CenterHorizontally) {
        Text(title, fontSize=24.sp, fontWeight=FontWeight.Bold, color=Navy); Spacer(Modifier.height(10.dp)); Text(desc, color=Color.Gray)
    }
}
@Composable
fun SettingsScreen(dark:Boolean, setDark:(Boolean)->Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text("Settings", fontSize=26.sp, fontWeight=FontWeight.Bold, color=Navy)
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment=Alignment.CenterVertically) { Text("Dark mode", Modifier.weight(1f)); Switch(checked=dark, onCheckedChange=setDark) }
        Spacer(Modifier.height(12.dp)); Text("Voice, AI provider, permissions, storage and privacy settings will be added as the app evolves.", color=Color.Gray)
    }
}
