package com.example.sshclient.ui.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sshclient.data.prefs.AppPrefs
import com.example.sshclient.data.prefs.CursorStyle
import com.example.sshclient.data.prefs.TerminalTheme
import com.example.sshclient.ui.theme.Line
import com.example.sshclient.ui.theme.Mono
import com.example.sshclient.ui.theme.TextLow
import kotlin.math.roundToInt

private data class ThemeSwatch(
    val theme: TerminalTheme, val name: String,
    val bg: Color, val fg: Color, val accent: Color
)

private val SWATCHES = listOf(
    ThemeSwatch(TerminalTheme.MATRIX, "Matrix", Color(0xFF000000), Color(0xFFE8E8E8), Color(0xFF50FA7B)),
    ThemeSwatch(TerminalTheme.DRACULA, "Dracula", Color(0xFF282A36), Color(0xFFF8F8F2), Color(0xFFBD93F9)),
    ThemeSwatch(TerminalTheme.NORD, "Nord", Color(0xFF2E3440), Color(0xFFD8DEE9), Color(0xFF88C0D0)),
    ThemeSwatch(TerminalTheme.SOLARIZED_DARK, "Solarized", Color(0xFF002B36), Color(0xFF839496), Color(0xFF2AA198)),
)

/** Terminal look controls, shared by the in-session sheet and Settings. */
@Composable
fun TerminalAppearanceControls(
    prefs: AppPrefs,
    onTheme: (TerminalTheme) -> Unit,
    onFontSize: (Float) -> Unit,
    onCursorStyle: (CursorStyle) -> Unit,
    onCursorBlink: (Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column {
            Label("Colour theme")
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                SWATCHES.forEach { s ->
                    val selected = prefs.theme == s.theme
                    Surface(
                        onClick = { onTheme(s.theme) },
                        shape = MaterialTheme.shapes.small,
                        color = s.bg,
                        border = BorderStroke(
                            if (selected) 2.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else Line
                        )
                    ) {
                        Column(Modifier.width(104.dp).padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("$ ", color = s.accent, fontFamily = Mono, fontSize = 12.sp)
                                Text("ls -la", color = s.fg, fontFamily = Mono, fontSize = 12.sp)
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(s.name, color = s.fg, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        Column {
            // Track the drag locally so the label follows the thumb, and
            // save only when the finger lifts.
            var dragging by remember(prefs.fontSize) { mutableFloatStateOf(prefs.fontSize) }
            Label("Text size: ${dragging.roundToInt()}")
            Slider(
                value = dragging,
                onValueChange = { dragging = it.roundToInt().toFloat() },
                onValueChangeFinished = { onFontSize(dragging) },
                valueRange = 8f..28f
            )
        }

        Column {
            Label("Cursor")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    CursorStyle.BLOCK to "Block",
                    CursorStyle.BAR to "Bar",
                    CursorStyle.UNDERLINE to "Underline"
                ).forEach { (cs, label) ->
                    FilterChip(
                        selected = prefs.cursorStyle == cs,
                        onClick = { onCursorStyle(cs) },
                        label = { Text(label) }
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Blinking cursor", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = prefs.cursorBlink, onCheckedChange = onCursorBlink)
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}
