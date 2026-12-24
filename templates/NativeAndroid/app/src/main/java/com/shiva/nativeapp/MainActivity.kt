package com.shiva.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF0B1020)
private val Panel = Color(0xFF151D32)
private val Accent = Color(0xFF75E0C1)
private val Muted = Color(0xFF9AA8BD)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val colors = darkColorScheme(
                primary = Accent,
                onPrimary = Ink,
                background = Ink,
                onBackground = Color(0xFFF4F7FB),
                surface = Panel,
                onSurface = Color(0xFFF4F7FB),
                secondary = Color(0xFF9CB8FF)
            )
            MaterialTheme(colorScheme = colors) {
                ShivaRebuildApp()
            }
        }
    }
}

private data class Project(
    val name: String,
    val category: String,
    val description: String,
    val status: String
)

private val projects = listOf(
    Project(
        "Dial for Help",
        "SERVICE PLATFORM",
        "A platform concept that brings everyday home services together in one place.",
        "IN PROGRESS"
    ),
    Project(
        "Native Android",
        "ANDROID DEVELOPMENT",
        "A native Android app built with Kotlin and Jetpack Compose.",
        "BUILDING"
    ),
    Project(
        "FastAPI Backend",
        "BACKEND DEVELOPMENT",
        "A Python API project exploring routes, request validation and server-side logic.",
        "LEARNING"
    )
)

@Composable
private fun ShivaRebuildApp() {
    var selectedTab by remember { mutableStateOf("Home") }
    var selectedProject by remember { mutableStateOf<Project?>(null) }
    var showAbout by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Ink,
        bottomBar = {
            NavigationBar(
                containerColor = Panel,
                contentColor = Color.White
            ) {
                listOf("Home", "Projects", "About").forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = {
                            Text(
                                when (tab) {
                                    "Home" -> "⌂"
                                    "Projects" -> "▦"
                                    else -> "◎"
                                },
                                fontSize = 20.sp
                            )
                        },
                        label = { Text(tab) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Accent,
                            selectedTextColor = Accent,
                            indicatorColor = Color(0xFF26364A),
                            unselectedIconColor = Muted,
                            unselectedTextColor = Muted
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("SHIVA REBUILD", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Text("Personal workspace", color = Muted, fontSize = 12.sp)
                }
                Surface(color = Color(0xFF203B3A), shape = RoundedCornerShape(50)) {
                    Text("●  ACTIVE", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                }
            }

            Spacer(Modifier.height(26.dp))

            when (selectedTab) {
                "Home" -> {
                    Text("BUILD. LEARN. REBUILD.", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("Turning ideas into\nreal projects.", color = Color.White, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(12.dp))
                    Text("A space to track experiments, products and the skills behind them.", color = Muted, fontSize = 14.sp, lineHeight = 21.sp)
                    Spacer(Modifier.height(22.dp))
                    Button(
                        onClick = { selectedTab = "Projects" },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Ink),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Text("EXPLORE MY PROJECTS", fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(22.dp))
                    Text("OVERVIEW", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatCard("03", "PROJECTS", Modifier.weight(1f))
                        StatCard("02", "CORE AREAS", Modifier.weight(1f))
                        StatCard("01", "MISSION", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(24.dp))
                    SectionHeading("FEATURED WORK", "Tap a card to see details")
                    ProjectCard(projects[0]) { selectedProject = projects[0] }
                    ProjectCard(projects[1]) { selectedProject = projects[1] }
                }
                "Projects" -> {
                    Text("THE WORKBENCH", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("Projects", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(8.dp))
                    Text("Ideas in progress, built one step at a time.", color = Muted, fontSize = 14.sp)
                    Spacer(Modifier.height(20.dp))
                    projects.forEach { project ->
                        ProjectCard(project) { selectedProject = project }
                    }
                }
                else -> {
                    Text("A LITTLE ABOUT THIS SPACE", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("Curiosity first.\nProgress always.", color = Color.White, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(14.dp))
                    Text("SHIVA REBUILD is a personal developer workspace: a place to learn by building, test ideas and keep improving.", color = Muted, fontSize = 15.sp, lineHeight = 23.sp)
                    Spacer(Modifier.height(22.dp))
                    InfoCard("FOCUS", "Native Android • Python • APIs • Web projects")
                    InfoCard("APP VERSION", "1.0 • Native Android")
                    InfoCard("PRINCIPLE", "Make it work. Make it clear. Make it better.")
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { showAbout = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent)
                    ) {
                        Text("WHAT IS THIS APP?")
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("SHIVA REBUILD  •  MADE TO KEEP MOVING", color = Color(0xFF65738A), fontSize = 9.sp, letterSpacing = 1.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }

    selectedProject?.let { project ->
        AlertDialog(
            onDismissRequest = { selectedProject = null },
            containerColor = Panel,
            title = { Text(project.name, color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(project.category, color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.height(10.dp))
                    Text(project.description, color = Muted, lineHeight = 22.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("STATUS  •  ${project.status}", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedProject = null }) {
                    Text("CLOSE", color = Accent)
                }
            }
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            containerColor = Panel,
            title = { Text("SHIVA REBUILD", color = Color.White) },
            text = { Text("This is a native Android application made with Kotlin and Jetpack Compose. The tabs, project cards and detail popups are interactive.", color = Muted, lineHeight = 22.sp) },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) { Text("GOT IT", color = Accent) }
            }
        )
    }
}

@Composable
private fun StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, color = Panel, shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(13.dp)) {
            Text(value, color = Accent, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text(label, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String) {
    Text(title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
    Text(subtitle, color = Muted, fontSize = 11.sp)
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun ProjectCard(project: Project, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 11.dp).clickable { onClick() },
        color = Panel,
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(17.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(project.category, color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text("↗", color = Accent, fontSize = 18.sp)
            }
            Spacer(Modifier.height(9.dp))
            Text(project.name, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Text(project.description, color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(12.dp))
            Text(project.status, color = Color(0xFFB8C7D9), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
    }
}

@Composable
private fun InfoCard(title: String, detail: String) {
    Surface(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp), color = Panel, shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Spacer(Modifier.height(6.dp))
            Text(detail, color = Color.White, fontSize = 14.sp)
        }
    }
}
