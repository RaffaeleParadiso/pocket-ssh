package com.example.sshclient.ui.terminal

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.HapticFeedbackConstants
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.example.sshclient.data.prefs.AppPrefs
import com.example.sshclient.data.prefs.CursorStyle
import androidx.compose.runtime.remember
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Handle the enclosing screen uses to drive the embedded xterm.js
 * terminal. Every call is a no-op until the page has reported ready.
 */
class TerminalWebViewController {
    internal var webView: WebView? = null
    internal val ready = MutableStateFlow(false)

    /** Whether the keyboard may show word suggestions (a setting). */
    internal var suggestions: Boolean = false

    /** Baseline for the pinch-to-zoom gesture. */
    internal var currentFontSize: Float = 14f

    suspend fun awaitReady() { ready.first { it } }

    private fun eval(js: String, cb: ((String?) -> Unit)? = null) {
        val v = webView ?: return
        if (!ready.value) return
        v.post { runCatching { v.evaluateJavascript(js) { r -> cb?.invoke(r) } } }
    }

    private fun js(s: String): String = JSONObject.quote(s)

    fun applyPrefs(prefs: AppPrefs) {
        if (suggestions != prefs.keyboardSuggestions) {
            suggestions = prefs.keyboardSuggestions
            // The keyboard only asks what kind of field this is when input
            // starts, so make it ask again.
            webView?.let { v ->
                val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.restartInput(v)
            }
        }
        currentFontSize = prefs.fontSize
        eval("setTerminalTheme('${prefs.theme.name}')")
        eval("setTerminalFontSize(${prefs.fontSize.toInt()})")
        eval(
            "setCursorStyle('${
                when (prefs.cursorStyle) {
                    CursorStyle.BLOCK -> "block"
                    CursorStyle.UNDERLINE -> "underline"
                    CursorStyle.BAR -> "bar"
                }
            }')"
        )
        eval("setCursorBlink(${prefs.cursorBlink})")
        eval("setScreenReports(${prefs.aiSuggestions && prefs.aiSendScreen})")
    }

    fun focus() {
        webView?.requestFocus()
        eval("focusTerminal()")
    }

    fun hideKeyboard() {
        val v = webView ?: return
        val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    fun scrollToBottom() = eval("scrollTerminal('bottom')")
    fun findNext(query: String) = eval("findNext(${js(query)})")
    fun findPrev(query: String) = eval("findPrev(${js(query)})")
    fun clearSearch() = eval("clearSearch()")
    fun clearSelection() = eval("clearSelection()")
    fun selectAll() = eval("selectAllText()")

    /** Web addresses in the recent output, newest first, each one complete even if it spans rows. */
    fun getLinks(callback: (List<String>) -> Unit) {
        eval("listUrls()") { raw ->
            val arr = runCatching { org.json.JSONArray(raw ?: "[]") }.getOrNull()
            callback(if (arr == null) emptyList() else (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() })
        }
    }

    fun getTranscript(callback: (String) -> Unit) {
        eval("getTranscript()") { raw ->
            // evaluateJavascript hands back a JSON-encoded string literal.
            val text = runCatching { JSONTokener(raw ?: "").nextValue() as? String }.getOrNull().orEmpty()
            callback(text)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TerminalWebView(
    output: Flow<ByteArray>,
    onInput: (String) -> Unit,
    onResize: (Int, Int) -> Unit,
    controller: TerminalWebViewController,
    modifier: Modifier = Modifier,
    onSelectionChange: (text: String, topRow: Int) -> Unit = { _, _ -> },
    onFontSizeChange: (Float) -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    onScrollStateChange: (atBottom: Boolean) -> Unit = {},
    /** The cursor's line up to the cursor, or null while a full-screen program owns the display. */
    onCursorLine: (String?) -> Unit = {},
    /** The last lines on screen; only reported while the owner shares the screen with AI suggestions. */
    onScreenTail: (String) -> Unit = {}
) {
    // The bridge object outlives recompositions; always call the latest lambdas.
    val input by rememberUpdatedState(onInput)
    val resize by rememberUpdatedState(onResize)
    val selection by rememberUpdatedState(onSelectionChange)
    val openUrl by rememberUpdatedState(onOpenUrl)
    val scrollState by rememberUpdatedState(onScrollStateChange)
    val cursorLine by rememberUpdatedState(onCursorLine)
    val screenTail by rememberUpdatedState(onScreenTail)
    val fontSize by rememberUpdatedState(onFontSizeChange)

    // Output is handed to the page one piece at a time, and the next piece
    // goes only once the page reports it has taken the previous one in
    // (the same idea as Termux's bounded queue between its reader thread
    // and its screen). A keystroke's echo is written at once, with no fixed
    // wait; during a burst, whatever arrives while the page is busy is
    // merged and delivered together, so the page never has a pile of
    // stale output to work through before it can show what is current.
    val written = remember { Channel<Unit>(Channel.CONFLATED) }
    LaunchedEffect(output, controller) {
        controller.awaitReady()
        output.collect { bytes ->
            val view = controller.webView ?: return@collect
            var off = 0
            while (off < bytes.size) {
                val len = minOf(BRIDGE_CHUNK, bytes.size - off)
                val b64 = Base64.encodeToString(bytes, off, len, Base64.NO_WRAP)
                while (written.tryReceive().isSuccess) { /* drop a late answer to an earlier piece */ }
                runCatching { view.evaluateJavascript("writeOutput('$b64')", null) }
                off += len
                // A page that is not running (app in the background) must not
                // hold the session up: after a short wait, carry on regardless.
                withTimeoutOrNull(WRITE_ACK_TIMEOUT_MS) { written.receive() }
            }
        }
    }

    AndroidView(
        factory = { ctx ->
            val main = Handler(Looper.getMainLooper())
            PinchableWebView(ctx, controller, onHardwareKey = { input(it) }) { fontSize(it) }.apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(android.graphics.Color.BLACK)
                isFocusable = true
                isFocusableInTouchMode = true
                overScrollMode = View.OVER_SCROLL_NEVER
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                // Selection is handled inside the page; no system long-press UI.
                isLongClickable = false
                isHapticFeedbackEnabled = true
                setOnLongClickListener { true }
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    useWideViewPort = false
                    loadWithOverviewMode = false
                    setSupportZoom(false)
                    textZoom = 100
                }
                val view = this
                addJavascriptInterface(
                    object {
                        // Bridge calls arrive on a WebView thread; hop to the
                        // main thread before touching Compose state.
                        @JavascriptInterface fun onReady() { main.post { controller.ready.value = true } }
                        @JavascriptInterface fun onWritten() { written.trySend(Unit) }
                        @JavascriptInterface fun onInput(data: String) { main.post { input(data) } }
                        @JavascriptInterface fun onResize(cols: Int, rows: Int) { main.post { resize(cols, rows) } }
                        @JavascriptInterface fun onSelectionChange(text: String, topRow: Int) {
                            main.post { selection(text, topRow) }
                        }
                        @JavascriptInterface fun onScrollState(atBottom: Boolean) { main.post { scrollState(atBottom) } }
                        @JavascriptInterface fun openUrl(url: String) { main.post { openUrl(url) } }
                        @JavascriptInterface fun onHandles(xs: Float, ys: Float, xe: Float, ye: Float) {
                            main.post { view.setHandleSpots(xs, ys, xe, ye) }
                        }
                        @JavascriptInterface fun onScreenTail(text: String) { main.post { screenTail(text) } }
                        @JavascriptInterface fun onCursorLine(text: String, known: Boolean) {
                            main.post { cursorLine(if (known) text else null) }
                        }
                        @JavascriptInterface fun onTap() { main.post { view.showKeyboard() } }
                        @JavascriptInterface fun haptic() {
                            main.post { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                        }
                        @JavascriptInterface fun log(msg: String) { Log.d(TAG, msg) }
                    },
                    "Android"
                )
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                        if (cm != null && cm.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                            Log.w(TAG, "${cm.message()} @${cm.sourceId()}:${cm.lineNumber()}")
                        }
                        return true
                    }
                }
                loadUrl("file:///android_asset/terminal.html")
            }.also { controller.webView = it }
        },
        modifier = modifier
    )

    DisposableEffect(controller) {
        onDispose {
            controller.ready.value = false
            controller.webView?.let { view ->
                runCatching {
                    view.stopLoading()
                    view.removeJavascriptInterface("Android")
                    (view.parent as? ViewGroup)?.removeView(view)
                    view.destroy()
                }
            }
            controller.webView = null
        }
    }
}

private const val TAG = "TerminalWebView"
private const val BRIDGE_CHUNK = 48_000
private const val WRITE_ACK_TIMEOUT_MS = 400L
private val DEL = 0x7f.toChar().toString()

/**
 * WebView that turns a two-finger pinch into a terminal font-size change
 * instead of a browser zoom (which would break the xterm.js layout).
 */
@SuppressLint("ClickableViewAccessibility", "ViewConstructor")
private class PinchableWebView(
    context: Context,
    private val controller: TerminalWebViewController,
    private val onHardwareKey: (String) -> Unit,
    private val onFontSizeChange: (Float) -> Unit
) : WebView(context) {

    /**
     * Physical keyboards (and anything else that injects key events) are
     * translated here and sent straight to the session. Left to the page,
     * fast key events are mis-read by xterm.js's mobile input shim and
     * characters come out doubled. The on-screen keyboard is unaffected:
     * it talks to the page through its input connection, not through here.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val seq = keySequence(event) ?: return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) onHardwareKey(seq)
        return true
    }

    /** Catch physical keys before the on-screen keyboard can turn them into predictions. */
    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
        val seq = keySequence(event) ?: return super.dispatchKeyEventPreIme(event)
        if (event.action == KeyEvent.ACTION_DOWN) onHardwareKey(seq)
        return true
    }

    override fun onCheckIsTextEditor(): Boolean = true

    /**
     * The on-screen keyboard talks to this connection instead of the web
     * page. By default it is told this is a plain no-suggestions field, so
     * it sends exactly what was pressed: no autocorrect, no word
     * predictions and no half-composed text for the page to mis-assemble.
     *
     * With the "Keyboard suggestions" setting on it is told this is
     * ordinary text instead, without the auto-correct or capitalise
     * flags: the suggestion bar appears, and the word being typed arrives
     * as "composing" text, which [TerminalInputConnection] turns into
     * plain key presses and backspaces.
     */
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = if (controller.suggestions) InputType.TYPE_CLASS_TEXT
        else InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        outAttrs.initialSelStart = 0
        outAttrs.initialSelEnd = 0
        return TerminalInputConnection()
    }

    /**
     * Where the two selection handles are (page pixels, top-left of each
     * 44-pixel touch target; negative = hidden). Android's edge swipe for
     * "back" is switched off over them, or dragging the handle of a
     * selection that starts at the screen edge would leave the terminal.
     */
    fun setHandleSpots(xs: Float, ys: Float, xe: Float, ye: Float) {
        if (android.os.Build.VERSION.SDK_INT < 29) return
        val d = resources.displayMetrics.density
        fun rect(x: Float, y: Float): android.graphics.Rect? =
            if (x < -60f || y < 0f) null
            else android.graphics.Rect(
                ((x - 8) * d).toInt().coerceAtLeast(0), ((y - 8) * d).toInt().coerceAtLeast(0),
                ((x + 52) * d).toInt(), ((y + 52) * d).toInt()
            )
        systemGestureExclusionRects = listOfNotNull(rect(xs, ys), rect(xe, ye))
    }

    fun showKeyboard() {
        requestFocus()
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(this, 0)
    }

    private inner class TerminalInputConnection : BaseInputConnection(this@PinchableWebView, false) {
        /** Text the keyboard is still composing; already echoed to the shell. */
        private var composing = ""

        private fun send(text: String) {
            if (text.isNotEmpty()) onHardwareKey(text.replace('\n', '\r'))
        }

        private fun backspace(codePoints: Int) {
            if (codePoints > 0) onHardwareKey(DEL.repeat(codePoints))
        }

        /** Turn the old composing text into [next] with the fewest keystrokes. */
        private fun replaceComposing(next: String) {
            val common = composing.commonPrefixWith(next)
            val stale = composing.substring(common.length)
            backspace(stale.codePointCount(0, stale.length))
            send(next.substring(common.length))
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            replaceComposing(text?.toString().orEmpty())
            composing = ""
            return true
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val next = text?.toString().orEmpty()
            replaceComposing(next)
            composing = next
            return true
        }

        override fun finishComposingText(): Boolean {
            composing = ""
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            composing = ""
            backspace(beforeLength)
            return true
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_DOWN) keySequence(event)?.let { onHardwareKey(it) }
            return true
        }

        override fun performEditorAction(actionCode: Int): Boolean {
            onHardwareKey("\r")
            return true
        }
    }

    private fun keySequence(e: KeyEvent): String? {
        if (e.isSystem) return null
        val named = when (e.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "\r"
            KeyEvent.KEYCODE_DEL -> "\u007f"
            KeyEvent.KEYCODE_FORWARD_DEL -> "\u001b[3~"
            KeyEvent.KEYCODE_TAB -> if (e.isShiftPressed) "\u001b[Z" else "\t"
            KeyEvent.KEYCODE_ESCAPE -> "\u001b"
            KeyEvent.KEYCODE_DPAD_UP -> "\u001b[A"
            KeyEvent.KEYCODE_DPAD_DOWN -> "\u001b[B"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "\u001b[C"
            KeyEvent.KEYCODE_DPAD_LEFT -> "\u001b[D"
            KeyEvent.KEYCODE_MOVE_HOME -> "\u001b[H"
            KeyEvent.KEYCODE_MOVE_END -> "\u001b[F"
            KeyEvent.KEYCODE_PAGE_UP -> "\u001b[5~"
            KeyEvent.KEYCODE_PAGE_DOWN -> "\u001b[6~"
            KeyEvent.KEYCODE_INSERT -> "\u001b[2~"
            KeyEvent.KEYCODE_F1 -> "\u001bOP"
            KeyEvent.KEYCODE_F2 -> "\u001bOQ"
            KeyEvent.KEYCODE_F3 -> "\u001bOR"
            KeyEvent.KEYCODE_F4 -> "\u001bOS"
            KeyEvent.KEYCODE_F5 -> "\u001b[15~"
            KeyEvent.KEYCODE_F6 -> "\u001b[17~"
            KeyEvent.KEYCODE_F7 -> "\u001b[18~"
            KeyEvent.KEYCODE_F8 -> "\u001b[19~"
            KeyEvent.KEYCODE_F9 -> "\u001b[20~"
            KeyEvent.KEYCODE_F10 -> "\u001b[21~"
            KeyEvent.KEYCODE_F11 -> "\u001b[23~"
            KeyEvent.KEYCODE_F12 -> "\u001b[24~"
            else -> null
        }
        if (named != null) return named

        // Printable key: resolve the character without Ctrl/Alt, then apply them.
        val plainMeta = e.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK).inv()
        val code = e.getUnicodeChar(plainMeta)
        if (code == 0 || (code and android.view.KeyCharacterMap.COMBINING_ACCENT) != 0) return null
        var out = String(Character.toChars(code))
        if (e.isCtrlPressed && out.length == 1) {
            val c = out[0].uppercaseChar()
            out = when {
                c in 'A'..'Z' -> (c.code - 'A'.code + 1).toChar().toString()
                c == ' ' || c == '@' -> "\u0000"
                c == '[' -> "\u001b"
                c == '\\' -> "\u001c"
                c == ']' -> "\u001d"
                c == '^' -> "\u001e"
                c == '_' -> "\u001f"
                else -> out
            }
        }
        if (e.isAltPressed) out = "\u001b$out"
        return out
    }

    private var fontSizeAtScaleStart = 14f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                fontSizeAtScaleStart = controller.currentFontSize
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val rounded = (fontSizeAtScaleStart * detector.scaleFactor)
                    .coerceIn(8f, 28f).toInt().toFloat()
                if (rounded != controller.currentFontSize) {
                    controller.currentFontSize = rounded
                    runCatching { evaluateJavascript("setTerminalFontSize(${rounded.toInt()});", null) }
                }
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                // Persist once, when the gesture is over.
                onFontSizeChange(controller.currentFontSize)
            }
        }
    )

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        return super.onTouchEvent(event)
    }
}
