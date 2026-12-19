package com.agri.app.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

@Composable
fun AgriRoot(vm: AppViewModel) {
    val c = LocalAgriColors.current
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val session by vm.session.collectAsState()
    val blocked by vm.blocked.collectAsState()
    val unlocked by vm.authUnlocked.collectAsState()
    val shareDraft by vm.shareDraft.collectAsState()
    val pendingOpen by vm.pendingOpenChat.collectAsState()

    LaunchedEffect(Unit) {
        vm.messages.collect { message ->
            runCatching { snackbar.showSnackbar(message) }
        }
    }

    LaunchedEffect(pendingOpen, session, unlocked) {
        val conversationId = pendingOpen
        if (conversationId != null && session != null && unlocked) {
            vm.pendingOpenChat.value = null
            nav.navigate("chat/${Uri.encode(conversationId)}") { launchSingleTop = true }
        }
    }

    LaunchedEffect(shareDraft, session, unlocked) {
        if (shareDraft != null && session != null && unlocked) {
            nav.navigate("share") { launchSingleTop = true }
        }
    }

    Box(Modifier.fillMaxSize().background(c.background)) {
        when {
            blocked != null -> BlockedScreen(vm, blocked ?: "")
            session == null -> PortalGateScreen(vm)
            else -> {
                NavHost(navController = nav, startDestination = "inbox", modifier = Modifier.fillMaxSize()) {
                    composable("inbox") {
                        InboxScreen(
                            vm = vm,
                            onOpenChat = { id -> nav.navigate("chat/${Uri.encode(id)}") },
                            onSearch = { nav.navigate("search") },
                            onSettings = { nav.navigate("settings") },
                        )
                    }
                    composable("search") {
                        SearchScreen(
                            vm = vm,
                            onBack = { runCatching { nav.popBackStack() } },
                            onOpenResult = { conversationId, messageId ->
                                nav.navigate("chat/${Uri.encode(conversationId)}?highlightId=${Uri.encode(messageId)}")
                            },
                        )
                    }
                    composable(
                        "chat/{conversationId}?highlightId={highlightId}",
                        arguments = listOf(
                            navArgument("conversationId") { type = NavType.StringType },
                            navArgument("highlightId") { type = NavType.StringType; nullable = true; defaultValue = null },
                        ),
                    ) { entry ->
                        val conversationId = entry.arguments?.getString("conversationId") ?: ""
                        val highlightId = entry.arguments?.getString("highlightId")
                        ChatScreen(
                            vm = vm,
                            conversationId = conversationId,
                            highlightId = highlightId,
                            onBack = { runCatching { nav.popBackStack() } },
                            onOpenMedia = { messageId, mode -> nav.navigate("media/${Uri.encode(messageId)}/${Uri.encode(mode)}") },
                        )
                    }
                    composable(
                        "media/{messageId}/{mode}",
                        arguments = listOf(
                            navArgument("messageId") { type = NavType.StringType },
                            navArgument("mode") { type = NavType.StringType },
                        ),
                    ) { entry ->
                        val messageId = entry.arguments?.getString("messageId") ?: ""
                        val mode = entry.arguments?.getString("mode") ?: "image"
                        val onBack = { runCatching { nav.popBackStack() }; Unit }
                        if (mode == "audio") AudioPreviewScreen(vm, messageId, onBack)
                        else MediaViewerScreen(vm, messageId, mode, onBack)
                    }
                    composable("share") {
                        ShareScreen(
                            vm = vm,
                            onDone = { conversationId ->
                                nav.navigate("chat/${Uri.encode(conversationId)}") {
                                    popUpTo("inbox") { inclusive = false }
                                    launchSingleTop = true
                                }
                            },
                            onCancel = {
                                vm.clearShareDraft()
                                if (!nav.popBackStack()) nav.navigate("inbox") { popUpTo("inbox") { inclusive = true } }
                            },
                        )
                    }
                    composable("settings") {
                        SettingsHomeScreen(vm = vm, onNavigate = { section -> nav.navigate("settings/$section") })
                    }
                    composable("settings/profile") { ProfileSettingsScreen(vm, onBack = { runCatching { nav.popBackStack() } }) }
                    composable("settings/privacy") { PrivacySettingsScreen(vm, onBack = { runCatching { nav.popBackStack() } }) }
                    composable("settings/security") { SecuritySettingsScreen(vm, onBack = { runCatching { nav.popBackStack() } }) }
                    composable("settings/appearance") { AppearanceSettingsScreen(vm, onBack = { runCatching { nav.popBackStack() } }) }
                    composable("settings/notifications") { NotificationSettingsScreen(vm, onBack = { runCatching { nav.popBackStack() } }) }
                    composable("settings/storage") { StorageSettingsScreen(vm, onBack = { runCatching { nav.popBackStack() } }) }
                    composable("settings/about") { AboutScreen(vm, onBack = { runCatching { nav.popBackStack() } }) }
                    composable("export") {
                        ExportSettingsScreen(
                            vm = vm,
                            onBack = { runCatching { nav.popBackStack() } },
                            onStarted = { nav.navigate("export/progress") },
                        )
                    }
                    composable("export/progress") {
                        ExportProgressScreen(
                            vm = vm,
                            onDone = {
                                nav.navigate("export/done") {
                                    popUpTo("export/progress") { inclusive = true }
                                }
                            },
                            onBack = { runCatching { nav.popBackStack() } },
                        )
                    }
                    composable("export/done") {
                        ExportDoneScreen(
                            vm = vm,
                            onBackToSettings = {
                                vm.resetExport()
                                nav.popBackStack("export", inclusive = false)
                            },
                            onHome = {
                                vm.resetExport()
                                nav.popBackStack("inbox", inclusive = false)
                            },
                        )
                    }
                }
                if (!unlocked) {
                    Box(Modifier.fillMaxSize()) { AppLockScreen(vm) }
                }
            }
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}
