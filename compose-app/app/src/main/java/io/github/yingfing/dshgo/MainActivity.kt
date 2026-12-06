package io.github.yingfing.dshgo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.yingfing.dshgo.ui.ChatScreen
import io.github.yingfing.dshgo.ui.SessionsScreen
import io.github.yingfing.dshgo.ui.HostsScreen
import io.github.yingfing.dshgo.ui.theme.DshTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppGraph.init(this)
        setContent {
            DshTheme { AppRoot() }
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@Composable
fun AppRoot() {
    val nav = rememberNavController()
    val tabs = listOf(
        Tab("chat", "会话", Icons.AutoMirrored.Filled.Chat),
        Tab("hosts", "主机", Icons.Filled.Dns),
    )
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: "chat"

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = "chat",
            modifier = Modifier.padding(padding),
        ) {
            composable("chat") { SessionsScreen(onOpenChat = { id ->
                nav.navigate("chat/$id")
            }) }
            composable("chat/{sessionId}") { entry ->
                ChatScreen(
                    sessionId = entry.arguments?.getString("sessionId") ?: "",
                    onBack = { nav.popBackStack() },
                    onOpenTerminal = {
                        nav.navigate("terminal/${entry.arguments?.getString("sessionId") ?: ""}")
                    },
                )
            }
            composable("terminal/{sessionId}") { entry ->
                io.github.yingfing.dshgo.ui.TerminalScreen(
                    sessionId = entry.arguments?.getString("sessionId") ?: "",
                    onBack = { nav.popBackStack() },
                )
            }
            composable("hosts") { HostsScreen() }
        }
    }
}
