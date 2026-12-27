package com.example.sshclient.ui.webview

import android.annotation.SuppressLint
import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TunnelWebViewScreen(
    listenHost: String,
    listenPort: Int,
    initialPath: String = "/",
    onBack: () -> Unit,
    viewModel: TunnelWebViewViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val view = LocalView.current
    val webDebug by viewModel.webDebugEnabled.collectAsStateWithLifecycle()

    // Chrome remote inspection: flip global flag whenever the pref changes.
    // The flag affects every WebView in the process, so we keep it scoped to
    // the user's explicit opt-in via Settings → Developer.
    LaunchedEffect(webDebug) { WebView.setWebContentsDebuggingEnabled(webDebug) }
    val homeUrl = remember(listenHost, listenPort, initialPath) {
        val path = if (initialPath.startsWith("/")) initialPath else "/$initialPath"
        "http://$listenHost:$listenPort$path"
    }
    var addressBar by remember { mutableStateOf(homeUrl) }
    var progress by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }

    val webView = remember {
        @SuppressLint("SetJavaScriptEnabled")
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.setSupportZoom(true)
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    loading = true
                    url?.let { addressBar = it }
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    loading = false
                    url?.let { addressBar = it }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progress = newProgress
                }
            }
        }
    }

    LaunchedEffect(homeUrl) { webView.loadUrl(homeUrl) }

    // Drive system-bar visibility from the [fullscreen] state. On dispose we
    // always restore the bars so leaving this screen never leaves the app
    // stuck in immersive mode.
    DisposableEffect(view, fullscreen) {
        val activity = context as? Activity
        val window = activity?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, !fullscreen)
            val controller = WindowInsetsControllerCompat(window, view)
            if (fullscreen) {
                // BEHAVIOR_DEFAULT: bars stay hidden and do NOT auto-reveal on
                // edge swipe (back gesture). With the previous SWIPE behavior
                // the first back press got eaten by the system to show the
                // bars, forcing a second press just to see our exit FAB.
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, true)
                WindowInsetsControllerCompat(window, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.removeAllViews()
            webView.destroy()
        }
    }

    BackHandler(enabled = true) {
        when {
            fullscreen -> fullscreen = false
            webView.canGoBack() -> webView.goBack()
            else -> onBack()
        }
    }

    Scaffold(
        topBar = {
            if (!fullscreen) {
                TopAppBar(
                    title = {
                        Column {
                            Text("Browser", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "via $listenHost:$listenPort",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.Default.Close, "Close") }
                    },
                    actions = {
                        IconButton(
                            onClick = { webView.goBack() },
                            enabled = webView.canGoBack()
                        ) { Icon(Icons.Default.ArrowBack, "Back") }
                        IconButton(
                            onClick = { webView.goForward() },
                            enabled = webView.canGoForward()
                        ) { Icon(Icons.Default.ArrowForward, "Forward") }
                        IconButton(onClick = { webView.reload() }) {
                            Icon(Icons.Default.Refresh, "Reload")
                        }
                        IconButton(onClick = { webView.loadUrl(homeUrl) }) {
                            Icon(Icons.Default.Home, "Home")
                        }
                        IconButton(onClick = { fullscreen = true }) {
                            Icon(Icons.Default.Fullscreen, "Fullscreen")
                        }
                    }
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(if (fullscreen) PaddingValues(0.dp) else padding)
                .fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (!fullscreen) {
                    OutlinedTextField(
                        value = addressBar,
                        onValueChange = { addressBar = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        singleLine = true,
                        label = { Text("URL") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go
                        ),
                        trailingIcon = {
                            TextButton(onClick = {
                                val url = addressBar.trim().let {
                                    if (it.startsWith("http://") || it.startsWith("https://")) it
                                    else "http://$it"
                                }
                                addressBar = url
                                webView.loadUrl(url)
                            }) { Text("Go") }
                        }
                    )
                }

                if (loading && progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        factory = { webView },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

        }
    }
}
