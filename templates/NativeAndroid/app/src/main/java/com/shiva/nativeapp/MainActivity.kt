package com.shiva.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Desktop = Color(0xFF0B1220)
private val Window = Color(0xFF121D30)
private val Tile = Color(0xFF1A2940)
private val Blue = Color(0xFF60A5FA)
private val Cyan = Color(0xFF67E8F9)
private val White = Color(0xFFF4F7FC)
private val Grey = Color(0xFF9AAAC0)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Blue,
                    onPrimary = Desktop,
                    background = Desktop,
                    onBackground = White,
                    surface = Window,
                    onSurface = White,
                    secondary = Cyan
                )
            ) {
                ShivaWorkspace()
            }
        }
    }
}

private data class WorkProject(
    val name: String,
    val kind: String,
    val description: String,
    val status: String,
    val symbol: String
)

private val workProjects = listOf(
    WorkProject(
        "Dial for Help", "WEB PLATFORM",
        "A service platform concept connecting people with everyday home assistance.",
        "IN PROGRESS", "DH"
    ),
    WorkProject(
        "Native Android", "KOTLIN • ANDROID",
        "A native Android workspace built with Kotlin and Jetpack Compose.",
        "BUILDING", "AN"
    ),
    WorkProject(
        "FastAPI Backend", "PYTHON • API",
        "Learning backend routes, request validation and server-side application logic.",
        "LEARNING", "PY"
    )
)

@Composable
private fun ShivaWorkspace() {
    var tab by remember { mutableStateOf("Home") }
    var opened by remember { mutableStateOf<WorkProject?>(null) }
    var showQuickPanel by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Desktop,
        bottomBar = { Taskbar(tab) { tab = it } }
    ) { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            WindowTopBar()
            Spacer(Modifier.height(20.dp))

            when (tab) {
                "Home" -> {
                    Text("PERSONAL WORKSPACE  /  HOME", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
                    Spacer(Modifier.height(9.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(listOf(Color(0xFF183B66), Color(0xFF172C48), Color(0xFF18233A))),
                                RoundedCornerShape(24.dp)
                            )
                            .padding(20.dp)
                    ) {
                        Column {
                            Surface(color = Color(0x334DA3FF), shape = RoundedCornerShape(30.dp)) {
                                Text("  ✦  DEVELOPER MODE  ", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 7.dp))
                            }
                            Spacer(Modifier.height(16.dp))
                            Text("Welcome to your\nworkspace.", color = White, fontSize = 29.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold)
                            Spacer(Modifier.height(9.dp))
                            Text("Build ideas. Explore technology. Keep improving.", color = Color(0xFFD0DCEC), fontSize = 13.sp, lineHeight = 19.sp)
                            Spacer(Modifier.height(18.dp))
                            Button(
                                onClick = { tab = "Projects" },
                                colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = Desktop),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Open projects  →", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))
                    SectionLabel("QUICK ACCESS", "Your pinned workspace shortcuts")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ShortcutTile("▦", "Projects", Modifier.weight(1f)) { tab = "Projects" }
                        ShortcutTile("⚙", "About", Modifier.weight(1f)) { tab = "About" }
                        ShortcutTile("⌘", "Quick panel", Modifier.weight(1f)) { showQuickPanel = true }
                    }

                    Spacer(Modifier.height(23.dp))
                    SectionLabel("RECENT PROJECTS", "Select a window to view details")
                    workProjects.take(2).forEach { project ->
                        ProjectWindow(project) { opened = project }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().background(Window, RoundedCornerShape(16.dp)).padding(15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("◈", color = Cyan, fontSize = 22.sp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("BUILD STATUS", color = White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Text("Workspace is ready for the next idea.", color = Grey, fontSize = 11.sp)
                        }
                        Surface(color = Color(0xFF17483F), shape = CircleShape) {
                            Text(" READY ", color = Color(0xFF7CE7C0), fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(7.dp))
                        }
                    }
                }

                "Projects" -> {
                    Text("FILE EXPLORER  /  PROJECTS", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("My projects", color = White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                    Text("A collection of things being built and learned.", color = Grey, fontSize = 13.sp)
                    Spacer(Modifier.height(18.dp))
                    Row(
                        Modifier.fillMaxWidth().background(Window, RoundedCornerShape(12.dp)).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("⌕", color = Blue, fontSize = 22.sp)
                        Spacer(Modifier.width(9.dp))
                        Text("This device  ›  Projects", color = Grey, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(14.dp))
                    workProjects.forEach { project -> ProjectWindow(project) { opened = project } }
                }

                else -> {
                    Text("SYSTEM  /  ABOUT", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(10.dp))
                    Text("About this\nworkspace.", color = White, fontSize = 30.sp, lineHeight = 35.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(10.dp))
                    Text("SHIVA REBUILD is a personal developer space made for learning through practical projects and experimenting with new technology.", color = Grey, fontSize = 14.sp, lineHeight = 22.sp)
                    Spacer(Modifier.height(20.dp))
                    InfoWindow("PROFILE", "Independent learner • App and backend development")
                    InfoWindow("TECH STACK", "Kotlin • Jetpack Compose • Python • FastAPI • Git")
                    InfoWindow("APP DETAILS", "Version 1.1 • Native Android")
                    InfoWindow("DESIGN", "Windows-inspired workspace interface")
                }
            }

            Spacer(Modifier.height(20.dp))
            Text("SHIVA REBUILD  •  BUILD / LEARN / REPEAT", color = Color(0xFF64748B), fontSize = 9.sp, letterSpacing = 1.1.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(8.dp))
        }
    }

    opened?.let { project ->
        AlertDialog(
            onDismissRequest = { opened = null },
            containerColor = Window,
            title = { Text(project.name, color = White, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(project.kind, color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.height(10.dp))
                    Text(project.description, color = Grey, lineHeight = 21.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("STATUS  •  ${project.status}", color = Blue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            },
            confirmButton = {
                TextButton(onClick = { opened = null }) { Text("CLOSE", color = Cyan) }
            }
        )
    }

    if (showQuickPanel) {
        AlertDialog(
            onDismissRequest = { showQuickPanel = false },
            containerColor = Window,
            title = { Text("Quick panel", color = White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("SHIVA REBUILD", color = Cyan, fontWeight = FontWeight.Bold)
                    Text("Workspace shortcuts", color = Grey)
                    Text("• Projects: browse current work", color = White)
                    Text("• About: view app and technology details", color = White)
                    Text("• Home: return to the dashboard", color = White)
                }
            },
            confirmButton = { TextButton(onClick = { showQuickPanel = false }) { Text("DONE", color = Cyan) } }
        )
    }
}

@Composable
private fun WindowTopBar() {
    Row(
        modifier = Modifier.fillMaxWidth().background(Window, RoundedCornerShape(15.dp)).padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(8.dp).background(Color(0xFFF87171), CircleShape))
            Box(Modifier.size(8.dp).background(Color(0xFFFBBF24), CircleShape))
            Box(Modifier.size(8.dp).background(Color(0xFF4ADE80), CircleShape))
        }
        Spacer(Modifier.width(12.dp))
        Text("▦", color = Blue, fontSize = 17.sp)
        Spacer(Modifier.width(8.dp))
        Text("SHIVA REBUILD", color = White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Spacer(Modifier.weight(1f))
        Text("v1.1", color = Grey, fontSize = 10.sp)
    }
}

@Composable
private fun Taskbar(selected: String, onSelect: (String) -> Unit) {
    NavigationBar(containerColor = Color(0xFF101B2D), contentColor = White, tonalElevation = 10.dp) {
        listOf("Home", "Projects", "About").forEach { item ->
            NavigationBarItem(
                selected = selected == item,
                onClick = { onSelect(item) },
                icon = {
                    Text(
                        when (item) { "Home" -> "⊞"; "Projects" -> "▤"; else -> "ⓘ" },
                        fontSize = 20.sp
                    )
                },
                label = { Text(item, fontSize = 10.sp) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Cyan,
                    selectedTextColor = Cyan,
                    indicatorColor = Color(0xFF203B5C),
                    unselectedIconColor = Grey,
                    unselectedTextColor = Grey
                )
            )
        }
    }
}

@Composable
private fun SectionLabel(title: String, subtitle: String) {
    Text(title, color = White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
    Spacer(Modifier.height(3.dp))
    Text(subtitle, color = Grey, fontSize = 11.sp)
    Spacer(Modifier.height(11.dp))
}

@Composable
private fun ShortcutTile(symbol: String, title: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(modifier = modifier.clickable { onClick() }, color = Tile, shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.padding(vertical = 15.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(symbol, color = Cyan, fontSize = 24.sp)
            Spacer(Modifier.height(7.dp))
            Text(title, color = White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ProjectWindow(project: WorkProject, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 11.dp).clickable { onClick() },
        color = Window,
        shape = RoundedCornerShape(17.dp)
    ) {
        Column(Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(42.dp).background(
                        Brush.linearGradient(listOf(Color(0xFF1D4D78), Color(0xFF273A60))),
                        RoundedCornerShape(12.dp)
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(project.symbol, color = Cyan, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(project.name, color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(project.kind, color = Grey, fontSize = 9.sp, letterSpacing = 0.8.sp)
                }
                Text("↗", color = Blue, fontSize = 20.sp)
            }
            Spacer(Modifier.height(11.dp))
            Text(project.description, color = Grey, fontSize = 11.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(11.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(Cyan, CircleShape))
                Spacer(Modifier.width(7.dp))
                Text(project.status, color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.weight(1f))
                Text("OPEN WINDOW  →", color = Blue, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun InfoWindow(title: String, detail: String) {
    Surface(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp), color = Window, shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
            Spacer(Modifier.height(6.dp))
            Text(detail, color = White, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}
