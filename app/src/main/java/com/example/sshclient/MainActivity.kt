package com.example.sshclient

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import com.example.sshclient.ssh.agents.AgentNotifier
import com.example.sshclient.ui.AppNavGraph
import com.example.sshclient.ui.IncomingUriRouter
import com.example.sshclient.ui.security.AppLockGate
import com.example.sshclient.ui.security.AppLockViewModel
import com.example.sshclient.ui.theme.SshClientTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var uriRouter: IncomingUriRouter

    private lateinit var lockVm: AppLockViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        lockVm = ViewModelProvider(this)[AppLockViewModel::class.java]
        // Hold the splash until we know whether the app starts locked.
        splash.setKeepOnScreenCondition { lockVm.locked.value == null }

        // Only a fresh launch carries a link to act on; a recreated
        // activity (rotation) would otherwise open it a second time.
        if (savedInstanceState == null) route(intent)

        setContent {
            SshClientTheme {
                AppLockGate {
                    AppNavGraph()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lockVm.onForeground()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) lockVm.onBackground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        route(intent)
    }

    private fun route(intent: Intent?) {
        intent ?: return
        if (intent.action == AgentNotifier.ACTION_OPEN_AGENTS) {
            uriRouter.openAgents(intent.getIntExtra(AgentNotifier.EXTRA_PROFILE_ID, -1))
        } else {
            uriRouter.handle(intent.data)
        }
    }
}
