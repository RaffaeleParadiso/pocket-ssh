package com.example.sshclient.ui.theme

import androidx.compose.ui.graphics.Color

/*
 * "Rack panel" palette.
 *
 * Graphite-blue surfaces (never pure black, so the terminal pane reads as
 * the darkest thing on screen), one warm amber accent for anything the
 * user can act on, and LED colours reserved strictly for link status.
 */

// ── Surfaces ──────────────────────────────────────────────────────────
val Ink0 = Color(0xFF0C0F14)   // window background
val Ink1 = Color(0xFF12161D)   // app bars, sheets
val Ink2 = Color(0xFF181D26)   // cards
val Ink3 = Color(0xFF1F2530)   // raised / pressed / inputs
val Ink4 = Color(0xFF2A3140)   // highest
val Line = Color(0xFF2B3341)   // card outlines
val LineSoft = Color(0xFF1F2632)
val Outline = Color(0xFF4A5468)   // input borders, switch thumbs

// ── Text ──────────────────────────────────────────────────────────────
val TextHigh = Color(0xFFE7EAF0)
val TextMid = Color(0xFF9AA4B5)
val TextLow = Color(0xFF687386)

// ── Accent (amber phosphor) ───────────────────────────────────────────
val Amber = Color(0xFFF2A93B)
val AmberBright = Color(0xFFFFC466)
val AmberDim = Color(0xFF3A2A10)
val OnAmber = Color(0xFF231600)

// ── Status LEDs ───────────────────────────────────────────────────────
val LedGreen = Color(0xFF4CC38A)
val LedGreenDim = Color(0xFF12301F)
val LedBlue = Color(0xFF6AA9FF)
val LedBlueDim = Color(0xFF14263F)
val LedRed = Color(0xFFF2666A)
val LedRedDim = Color(0xFF3A1719)
val LedOff = Color(0xFF4A5363)
val LedYellow = Color(0xFFE5C04B)

object TerminalTokens {
    val Background = Color(0xFF000000)
    val ToolbarBg = Ink1
    val ToolbarIcon = TextMid
    val KeyBg = Ink2
    val KeyBorder = Line
    val KeyText = Color(0xFFC3CAD6)
}
