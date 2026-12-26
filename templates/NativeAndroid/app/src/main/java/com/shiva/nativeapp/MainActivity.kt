package com.shiva.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val FixerPurple = Color(0xFF6845E8)
private val FixerBlue = Color(0xFF168CF5)
private val Page = Color(0xFFF8F8FC)
private val Ink = Color(0xFF17172A)
private val Muted = Color(0xFF85859A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { FixerApp() }
    }
}

private data class ChatPreview(
    val name: String,
    val message: String,
    val time: String,
    val initials: String,
    val color: Color,
    val unread: Int = 0
)

@Composable
private fun FixerApp() {
    var showSplash by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(1400)
        showSplash = false
    }
    var selectedTab by remember { mutableStateOf("Chats") }
    val previews = listOf(
        ChatPreview("Aarav", "Your conversations will feel at home here.", "9:41", "A", Color(0xFFE9DFFF), 2),
        ChatPreview("Maya", "A place for the people who matter.", "Yesterday", "M", Color(0xFFFFE6DC)),
        ChatPreview("FIXER Community", "Your groups and communities, together.", "Tue", "F", Color(0xFFDDEBFF))
    )

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = FixerPurple,
            secondary = FixerBlue,
            background = Page,
            surface = Color.White,
            onBackground = Ink,
            onSurface = Ink
        )
    ) {
        if (showSplash) {
            FixerSplashScreen()
        } else {
        Scaffold(
            containerColor = Page,
            bottomBar = {
                NavigationBar(containerColor = Color.White, tonalElevation = 2.dp) {
                    val tabs = listOf("Chats", "Updates", "Communities", "You")
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            icon = {
                                Text(
                                    when (tab) {
                                        "Chats" -> "●"
                                        "Updates" -> "◉"
                                        "Communities" -> "◎"
                                        else -> "○"
                                    },
                                    fontSize = 19.sp,
                                    color = if (selectedTab == tab) FixerPurple else Muted
                                )
                            },
                            label = { Text(tab, fontSize = 10.sp, maxLines = 1) },
                            alwaysShowLabel = true
                        )
                    }
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("FIXER", fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, color = Ink, letterSpacing = 1.sp)
                        Text("Some conversations deserve another chance.", fontSize = 10.sp, color = Muted)
                    }
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(Color(0xFFF0EBFF), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("F", color = FixerPurple, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    }
                }

                when (selectedTab) {
                    "Chats" -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 17.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Messages", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.weight(1f))
                            Text("＋", fontSize = 27.sp, color = FixerPurple)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .background(Color.White, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("⌕", fontSize = 22.sp, color = Muted)
                            Spacer(Modifier.width(10.dp))
                            Text("Search conversations", color = Muted, fontSize = 14.sp)
                        }
                        Text(
                            "YOUR PEOPLE",
                            color = Muted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp,
                            modifier = Modifier.padding(start = 20.dp, top = 22.dp, bottom = 12.dp)
                        )
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(previews) { chat ->
                                ChatRow(chat)
                            }
                            item {
                                Text(
                                    "Preview conversations — live messaging is the next development milestone.",
                                    color = Muted,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)
                                )
                            }
                        }
                    }
                    "Updates" -> SimpleSection("Updates", "Stories and status updates will live here.")
                    "Communities" -> SimpleSection("Communities", "Find your people and join conversations.")
                    else -> SimpleSection("Your profile", "Your FIXER identity and account settings.")
                }
            }
        }
        }
    }
}

@Composable
private fun FixerSplashScreen() {
    Box(
        modifier = Modifier.fillMaxSize().background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.fixer_logo),
            contentDescription = "FIXER logo",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
private fun ChatRow(chat: ChatPreview) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(chat.color, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(chat.initials, color = FixerPurple, fontWeight = FontWeight.Bold, fontSize = 19.sp)
        }
        Spacer(Modifier.width(13.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(chat.name, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.height(4.dp))
            Text(chat.message, color = Muted, fontSize = 12.sp, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(chat.time, color = Muted, fontSize = 10.sp)
            if (chat.unread > 0) {
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .background(FixerPurple, CircleShape)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(chat.unread.toString(), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SimpleSection(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(74.dp)
                .background(Color(0xFFF0EBFF), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text("F", color = FixerPurple, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp)
        }
        Spacer(Modifier.height(18.dp))
        Text(title, color = Ink, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, color = Muted, fontSize = 13.sp)
    }
}
