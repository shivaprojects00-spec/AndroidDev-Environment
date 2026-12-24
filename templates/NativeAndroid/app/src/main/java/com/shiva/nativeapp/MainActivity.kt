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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF0B1220)
private val Panel = Color(0xFF142238)
private val Card = Color(0xFF1B2D46)
private val Accent = Color(0xFF66AFFF)
private val Mint = Color(0xFF67E8C2)
private val MainText = Color(0xFFF4F7FC)
private val Muted = Color(0xFFA5B4C8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ShivaApp() }
    }
}

private data class MiniApp(val title: String, val subtitle: String, val icon: String)

private val miniApps = listOf(
    MiniApp("Notes", "Write and keep quick notes", "✎"),
    MiniApp("Calculator", "Basic everyday calculations", "＋"),
    MiniApp("Projects", "Your development projects", "▦"),
    MiniApp("About", "App information and technology", "ⓘ")
)

@Composable
private fun ShivaApp() {
    var section by remember { mutableStateOf("Home") }
    var openedApp by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var savedNote by remember { mutableStateOf("") }
    var firstNumber by remember { mutableStateOf("") }
    var secondNumber by remember { mutableStateOf("") }
    var calcResult by remember { mutableStateOf("Result will appear here") }
    var darkMode by remember { mutableStateOf(true) }
    var notifications by remember { mutableStateOf(true) }

    val bg = if (darkMode) Ink else Color(0xFFF1F5F9)
    val panel = if (darkMode) Panel else Color.White
    val fg = if (darkMode) MainText else Color(0xFF142238)
    val muted = if (darkMode) Muted else Color(0xFF526176)

    MaterialTheme(colorScheme = if (darkMode) darkColorScheme(primary = Accent, background = Ink, surface = Panel) else lightColorScheme(primary = Color(0xFF1769AA))) {
        Scaffold(
            containerColor = bg,
            bottomBar = {
                NavigationBar(containerColor = panel) {
                    listOf("Home", "Apps", "Tools", "Settings").forEach { item ->
                        NavigationBarItem(
                            selected = section == item,
                            onClick = { section = item; openedApp = "" },
                            icon = { Text(when(item) { "Home" -> "⌂"; "Apps" -> "▦"; "Tools" -> "⌘"; else -> "⚙" }, fontSize = 19.sp) },
                            label = { Text(item, fontSize = 10.sp) }
                        )
                    }
                }
            }
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("SHIVA REBUILD", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                        Text(when { openedApp.isNotEmpty() -> "Apps  /  $openedApp"; else -> "Your personal hub" }, color = fg, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    }
                    Surface(color = panel, shape = CircleShape) {
                        Text("SR", color = Accent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(13.dp))
                    }
                }
                Spacer(Modifier.height(22.dp))

                when {
                    openedApp == "Notes" -> {
                        Heading("NOTES", "A simple place for your thoughts", fg, muted)
                        OutlinedTextField(value = note, onValueChange = { note = it }, modifier = Modifier.fillMaxWidth().height(190.dp), label = { Text("Write a note") }, placeholder = { Text("Start typing...") })
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { savedNote = note }, modifier = Modifier.fillMaxWidth()) { Text("Save note") }
                        Text(if (savedNote.isNotEmpty()) "Saved in this app session: ${savedNote.length} characters" else "Notes stay available while this app remains open.", color = muted, fontSize = 11.sp)
                        TextButton(onClick = { openedApp = ""; section = "Apps" }) { Text("← Back to Apps") }
                    }
                    openedApp == "Calculator" -> {
                        Heading("CALCULATOR", "Basic calculator", fg, muted)
                        OutlinedTextField(firstNumber, { firstNumber = it }, label = { Text("First number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(secondNumber, { secondNumber = it }, label = { Text("Second number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(12.dp))
                        Text(calcResult, color = Mint, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("+", "−", "×", "÷").forEach { op ->
                                Button(onClick = {
                                    val a = firstNumber.toDoubleOrNull()
                                    val b = secondNumber.toDoubleOrNull()
                                    calcResult = if (a == null || b == null) "Enter two valid numbers" else when(op) {
                                        "+" -> "Result: ${a + b}"
                                        "−" -> "Result: ${a - b}"
                                        "×" -> "Result: ${a * b}"
                                        else -> if (b == 0.0) "Cannot divide by zero" else "Result: ${a / b}"
                                    }
                                }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) { Text(op) }
                            }
                        }
                        TextButton(onClick = { openedApp = ""; section = "Apps" }) { Text("← Back to Apps") }
                    }
                    openedApp == "Projects" -> {
                        Heading("PROJECTS", "Things you're building and learning", fg, muted)
                        InfoCard("Dial for Help", "Home-service assistance platform concept • In progress", panel, fg, muted)
                        InfoCard("Native Android", "Kotlin and Jetpack Compose app • Building", panel, fg, muted)
                        InfoCard("FastAPI Backend", "Python API and request validation • Learning", panel, fg, muted)
                        TextButton(onClick = { openedApp = ""; section = "Apps" }) { Text("← Back to Apps") }
                    }
                    openedApp == "About" -> {
                        Heading("ABOUT", "SHIVA REBUILD • Version 1.2", fg, muted)
                        InfoCard("Purpose", "A personal hub for useful mini-apps, tools and development projects.", panel, fg, muted)
                        InfoCard("Technology", "Native Android • Kotlin • Jetpack Compose", panel, fg, muted)
                        TextButton(onClick = { openedApp = ""; section = "Apps" }) { Text("← Back to Apps") }
                    }
                    section == "Home" -> {
                        Surface(color = panel, shape = RoundedCornerShape(22.dp)) {
                            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                                Text("HELLO, SHIVA", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                                Spacer(Modifier.height(10.dp))
                                Text("One app. Many possibilities.", color = fg, fontSize = 26.sp, lineHeight = 31.sp, fontWeight = FontWeight.ExtraBold)
                                Spacer(Modifier.height(8.dp))
                                Text("Your personal collection of apps, tools, settings and projects.", color = muted, fontSize = 13.sp, lineHeight = 19.sp)
                                Spacer(Modifier.height(17.dp))
                                Button(onClick = { section = "Apps" }) { Text("Explore apps  →") }
                            }
                        }
                        Spacer(Modifier.height(22.dp))
                        Heading("YOUR SPACE", "Jump back into a section", fg, muted)
                        listOf("Apps" to "Open mini-apps and programs", "Tools" to "Useful utilities and shortcuts", "Settings" to "Personalize your app").forEach { (name, desc) ->
                            InfoCard(name, desc, panel, fg, muted) { section = name; openedApp = "" }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("RECENT PROJECTS", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                        Text("Dial for Help  •  Native Android  •  FastAPI", color = muted, fontSize = 12.sp)
                    }
                    section == "Apps" -> {
                        Heading("APP LIBRARY", "Choose a program to open", fg, muted)
                        miniApps.forEach { app ->
                            InfoCard("${app.icon}   ${app.title}", app.subtitle, panel, fg, muted) { openedApp = app.title }
                        }
                    }
                    section == "Tools" -> {
                        Heading("TOOLS", "Small utilities inside your hub", fg, muted)
                        InfoCard("Calculator", "Add, subtract, multiply and divide two numbers", panel, fg, muted) { openedApp = "Calculator" }
                        InfoCard("Quick Notes", "Write and save a note during this session", panel, fg, muted) { openedApp = "Notes" }
                        InfoCard("Project Directory", "View your current development projects", panel, fg, muted) { openedApp = "Projects" }
                    }
                    else -> {
                        Heading("SETTINGS", "Control your app experience", fg, muted)
                        SettingRow("Dark appearance", "Switch between dark and light themes", darkMode, { darkMode = it }, panel, fg, muted)
                        SettingRow("Notifications", "Local app notification preference", notifications, { notifications = it }, panel, fg, muted)
                        InfoCard("App version", "SHIVA REBUILD  •  1.2", panel, fg, muted)
                        InfoCard("Privacy", "Notes are kept only in the current app session in this version.", panel, fg, muted)
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("SHIVA REBUILD  •  MADE TO GROW", color = muted, fontSize = 9.sp, letterSpacing = 1.2.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun Heading(title: String, subtitle: String, fg: Color, muted: Color) {
    Text(title, color = Accent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.7.sp)
    Spacer(Modifier.height(6.dp))
    Text(subtitle, color = fg, fontSize = 21.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(15.dp))
}

@Composable
private fun InfoCard(title: String, description: String, panel: Color, fg: Color, muted: Color, onClick: (() -> Unit)? = null) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 11.dp).then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        color = panel,
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(5.dp))
                Text(description, color = muted, fontSize = 11.sp, lineHeight = 16.sp)
            }
            if (onClick != null) Text("›", color = Accent, fontSize = 24.sp)
        }
    }
}

@Composable
private fun SettingRow(title: String, description: String, checked: Boolean, onChecked: (Boolean) -> Unit, panel: Color, fg: Color, muted: Color) {
    Surface(color = panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 11.dp)) {
        Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = fg, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(description, color = muted, fontSize = 11.sp)
            }
            Switch(checked = checked, onCheckedChange = onChecked)
        }
    }
}
