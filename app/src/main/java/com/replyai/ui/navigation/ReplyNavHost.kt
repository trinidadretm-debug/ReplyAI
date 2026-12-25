package com.replyai.ui.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.replyai.ui.screens.*
import com.replyai.ui.theme.RA

object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val CHATS = "chats"
    const val AGENT = "agent"
    const val MODELS = "models"
    const val SETTINGS = "settings"
    const val CHAT = "chat/{chatId}"
    const val KNOWLEDGE = "knowledge"
    const val RULES = "rules"
    const val LOGS = "logs"
    const val DRAFTS = "drafts"
    const val APPOINTMENTS = "appointments"
    const val LINK = "link"
    const val SYNC = "sync"
    fun chat(id: String) = "chat/" + java.net.URLEncoder.encode(id, "UTF-8")
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Inicio", Icons.Rounded.Home),
    Tab(Routes.CHATS, "Chats", Icons.Rounded.Forum),
    Tab(Routes.AGENT, "Agente", Icons.Rounded.AutoAwesome),
    Tab(Routes.MODELS, "Modelos", Icons.Rounded.GridView),
    Tab(Routes.SETTINGS, "Ajustes", Icons.Rounded.Settings)
)

@Composable
fun ReplyNavHost(startOnboarding: Boolean) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = route in tabs.map { it.route }

    Box(Modifier.fillMaxSize()) {
        NavHost(
            navController = nav,
            startDestination = if (startOnboarding) Routes.ONBOARDING else Routes.HOME,
            enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 12 } },
            exitTransition = { fadeOut(tween(160)) },
            popEnterTransition = { fadeIn(tween(220)) },
            popExitTransition = { fadeOut(tween(160)) + slideOutHorizontally(tween(220)) { it / 12 } },
            modifier = Modifier.fillMaxSize()
        ) {
            composable(Routes.ONBOARDING) {
                OnboardingScreen(onFinished = {
                    nav.navigate(Routes.HOME) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
                })
            }
            composable(Routes.HOME) { HomeScreen(nav) }
            composable(Routes.CHATS) { ChatsScreen(onOpen = { nav.navigate(Routes.chat(it)) }) }
            composable(Routes.AGENT) { AgentScreen(onOpenKnowledge = { nav.navigate(Routes.KNOWLEDGE) }, onOpenRules = { nav.navigate(Routes.RULES) }) }
            composable(Routes.MODELS) { ProvidersScreen() }
            composable(Routes.SETTINGS) { SettingsScreen(nav) }
            composable(Routes.CHAT) { back ->
                val id = java.net.URLDecoder.decode(back.arguments?.getString("chatId").orEmpty(), "UTF-8")
                ChatDetailScreen(chatId = id, onBack = { nav.popBackStack() })
            }
            composable(Routes.KNOWLEDGE) { KnowledgeScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.RULES) { RulesScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.LOGS) { LogsScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.DRAFTS) { DraftsScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.APPOINTMENTS) { AppointmentsScreen(onBack = { nav.popBackStack() }, onOpenChat = { nav.navigate(Routes.chat(it)) }) }
            composable(Routes.LINK) { LinkScreen(onBack = { nav.popBackStack() }, onLinked = { nav.navigate(Routes.SYNC) { popUpTo(Routes.LINK) { inclusive = true } } }) }
            composable(Routes.SYNC) { SyncScreen(onBack = { nav.popBackStack() }) }
        }

        AnimatedVisibility(
            visible = showBar,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            FloatingBottomBar(current = route, onSelect = { nav.switchTab(it) })
        }
    }
}

fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Barra de navegación inferior flotante con indicador animado. */
@Composable
private fun FloatingBottomBar(current: String?, onSelect: (String) -> Unit) {
    val density = LocalDensity.current
    val positions = remember { mutableStateMapOf<String, Pair<Float, Float>>() }
    val selected = tabs.firstOrNull { it.route == current }?.route
    val target = positions[selected]
    val indicatorX by animateDpAsState(with(density) { (target?.first ?: 0f).toDp() }, spring(dampingRatio = 0.75f, stiffness = 500f), label = "x")
    val indicatorW by animateDpAsState(with(density) { (target?.second ?: 0f).toDp() }, spring(dampingRatio = 0.75f, stiffness = 500f), label = "w")

    Box(
        Modifier
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .fillMaxWidth()
            .height(64.dp)
            .shadow(16.dp, RoundedCornerShape(24.dp), ambientColor = RA.c.shadow, spotColor = RA.c.shadow)
            .clip(RoundedCornerShape(24.dp))
            .background(RA.c.surface)
            .padding(horizontal = 6.dp)
    ) {
        if (target != null) {
            Box(
                Modifier
                    .offset(x = indicatorX)
                    .align(Alignment.CenterStart)
                    .width(indicatorW)
                    .height(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(RA.c.primarySoft)
            )
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { tab ->
                val active = tab.route == selected
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .onGloballyPositioned { positions[tab.route] = it.positionInParent().x to it.size.width.toFloat() }
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(role = Role.Tab) { onSelect(tab.route) }
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    val color = if (active) RA.c.blueText else RA.c.textMuted
                    Icon(tab.icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                    Text(tab.label, style = MaterialTheme.typography.labelSmall, color = color)
                }
            }
        }
    }
}

private fun androidx.compose.ui.layout.LayoutCoordinates.positionInParent() =
    parentLayoutCoordinates?.localPositionOf(this, androidx.compose.ui.geometry.Offset.Zero) ?: androidx.compose.ui.geometry.Offset.Zero
