package com.example.sshclient.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The Material 3 baseline type scale, unmodified, on the phone's own
 * system font (so the app reads like the rest of Android):
 *
 *   title large 22 · title medium 16 medium · title small 14 medium
 *   body large 16 · body medium 14 · body small 12
 *   label large 14 medium · label medium 12 medium · label small 11 medium
 *
 * No custom sizes, no all-caps, no extra letter-spacing.
 */
val AppTypography = Typography()

/**
 * Monospace is reserved for text that is literally machine text: the
 * terminal, commands, file paths, key fingerprints.
 */
val Mono = FontFamily.Monospace
val MonoBody = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
val MonoSmall = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
