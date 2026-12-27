package com.example.sshclient.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.sshclient.ssh.SshSessionManager
import com.example.sshclient.ui.agents.AgentsScreen
import com.example.sshclient.ui.dashboard.DashboardScreen
import com.example.sshclient.ui.keys.ManagedKeysScreen
import com.example.sshclient.ui.logs.LogScreen
import com.example.sshclient.ui.profiles.ProfileEditorScreen
import com.example.sshclient.ui.profiles.ProfileListScreen
import com.example.sshclient.ui.settings.AppSettingsScreen
import com.example.sshclient.ui.sftp.SftpBrowserScreen
import com.example.sshclient.ui.terminal.TerminalScreen
import com.example.sshclient.ui.tunnels.TunnelsScreen
import com.example.sshclient.ui.webview.TunnelWebViewScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class AppShellViewModel @Inject constructor(
    val router: IncomingUriRouter,
    sessionManager: SshSessionManager
) : ViewModel() {
    val hasSessions: StateFlow<Boolean> = sessionManager.active
        .map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
}

private const val NAV_MS = 220

@Composable
fun AppNavGraph() {
    val navController = rememberNavController()
    val shell: AppShellViewModel = hiltViewModel()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        shell.router.routes.collect { route ->
            when (route) {
                is IncomingUriRouter.Route.OpenTerminal ->
                    navController.navigate("terminal/${route.profileId}") { launchSingleTop = true }
                is IncomingUriRouter.Route.OpenAgents ->
                    navController.navigate("agents/${route.profileId}") { launchSingleTop = true }
            }
        }
    }

    // The session notification (with its Disconnect action) needs this
    // permission on Android 13+. Ask the first time a session exists,
    // when the reason is obvious, rather than at launch.
    val hasSessions by shell.hasSessions.collectAsStateWithLifecycle()
    var askedForNotifications by rememberSaveable { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(hasSessions) {
        if (hasSessions && !askedForNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askedForNotifications = true
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    NavHost(
        navController = navController,
        startDestination = "profiles",
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        enterTransition = { fadeIn(tween(NAV_MS)) + slideInHorizontally(tween(NAV_MS)) { it / 12 } },
        exitTransition = { fadeOut(tween(NAV_MS / 2)) },
        popEnterTransition = { fadeIn(tween(NAV_MS)) },
        popExitTransition = { fadeOut(tween(NAV_MS / 2)) + slideOutHorizontally(tween(NAV_MS)) { it / 12 } }
    ) {
        composable("profiles") {
            ProfileListScreen(
                onConnect = { id -> navController.navigate("terminal/$id") { launchSingleTop = true } },
                onAdd = { navController.navigate("editor") { launchSingleTop = true } },
                onEdit = { id -> navController.navigate("editor?profileId=$id") { launchSingleTop = true } },
                onOpenSettings = { navController.navigate("settings") { launchSingleTop = true } },
                onOpenSftp = { id -> navController.navigate("sftp/$id") { launchSingleTop = true } },
                onOpenTunnels = { id -> navController.navigate("tunnels/$id") { launchSingleTop = true } },
                onOpenDashboard = { id -> navController.navigate("dashboard/$id") { launchSingleTop = true } },
                onOpenAgents = { id -> navController.navigate("agents/$id") { launchSingleTop = true } },
                onOpenLogs = { id -> navController.navigate("logs/$id") { launchSingleTop = true } }
            )
        }
        composable(
            "logs/{profileId}",
            arguments = listOf(navArgument("profileId") { type = NavType.IntType })
        ) { backStackEntry ->
            val profileId = backStackEntry.arguments!!.getInt("profileId")
            LogScreen(
                onBack = { navController.popBackStack() },
                onOpenTerminal = { navController.navigate("terminal/$profileId") { launchSingleTop = true } }
            )
        }
        composable(
            "agents/{profileId}",
            arguments = listOf(navArgument("profileId") { type = NavType.IntType })
        ) { backStackEntry ->
            val profileId = backStackEntry.arguments!!.getInt("profileId")
            AgentsScreen(
                onBack = { navController.popBackStack() },
                onOpenTerminal = { navController.navigate("terminal/$profileId") { launchSingleTop = true } }
            )
        }
        composable(
            "dashboard/{profileId}",
            arguments = listOf(navArgument("profileId") { type = NavType.IntType })
        ) {
            DashboardScreen(onBack = { navController.popBackStack() })
        }
        composable("settings") {
            AppSettingsScreen(
                onBack = { navController.popBackStack() },
                onManageKeys = { navController.navigate("keys") { launchSingleTop = true } }
            )
        }
        composable("keys") {
            ManagedKeysScreen(onBack = { navController.popBackStack() })
        }
        composable(
            "sftp/{profileId}",
            arguments = listOf(navArgument("profileId") { type = NavType.IntType })
        ) { backStackEntry ->
            val profileId = backStackEntry.arguments!!.getInt("profileId")
            SftpBrowserScreen(profileId = profileId, onBack = { navController.popBackStack() })
        }
        composable(
            "tunnels/{profileId}",
            arguments = listOf(navArgument("profileId") { type = NavType.IntType })
        ) {
            TunnelsScreen(
                onBack = { navController.popBackStack() },
                onOpenInBrowser = { host, port ->
                    navController.navigate("webview/$host/$port") { launchSingleTop = true }
                }
            )
        }
        composable(
            "webview/{host}/{port}",
            arguments = listOf(
                navArgument("host") { type = NavType.StringType },
                navArgument("port") { type = NavType.IntType }
            )
        ) { backStackEntry ->
            val host = backStackEntry.arguments!!.getString("host") ?: "127.0.0.1"
            val port = backStackEntry.arguments!!.getInt("port")
            TunnelWebViewScreen(
                listenHost = host,
                listenPort = port,
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            "editor?profileId={profileId}",
            arguments = listOf(navArgument("profileId") { type = NavType.IntType; defaultValue = -1 })
        ) {
            ProfileEditorScreen(
                onSaved = { navController.popBackStack() },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            "terminal/{profileId}",
            arguments = listOf(navArgument("profileId") { type = NavType.IntType })
        ) { backStackEntry ->
            val profileId = backStackEntry.arguments!!.getInt("profileId")
            TerminalScreen(
                profileId = profileId,
                onBack = { navController.popBackStack() },
                onOpenSftp = { navController.navigate("sftp/$profileId") { launchSingleTop = true } },
                onOpenTunnels = { navController.navigate("tunnels/$profileId") { launchSingleTop = true } },
                onOpenAgents = { navController.navigate("agents/$profileId") { launchSingleTop = true } },
                onSwitchSession = { targetId ->
                    if (targetId != profileId) {
                        navController.navigate("terminal/$targetId") {
                            popUpTo("profiles")
                            launchSingleTop = true
                        }
                    }
                }
            )
        }
    }
}
