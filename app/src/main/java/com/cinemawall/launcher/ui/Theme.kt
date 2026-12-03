package com.cinemawall.launcher.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

data class CwTheme(
    val name: String,
    val blurb: String,
    val accent: Color,
    val base: Color,
    val surface: Color,
    val surface2: Color,
    val text2: Color,
    val muted: Color,
    /** Colour the scrims fade to, over artwork. */
    val tint: Color,
    /** Artwork palette used on Home for this theme. */
    val heroScene: Int,
)

val Themes = listOf(
    CwTheme(
        "Ember", "Warm plum and amber",
        accent = Color(0xFFFFB37A), base = Color(0xFF140D1C), surface = Color(0xFF1D1427),
        surface2 = Color(0xFF2C2138), text2 = Color(0xFFD8CFE0), muted = Color(0xFFB9AEC6),
        tint = Color(0xFF0E0814), heroScene = 6,
    ),
    CwTheme(
        "Midnight", "Deep navy and ice blue",
        accent = Color(0xFF7AD7FF), base = Color(0xFF070B16), surface = Color(0xFF111A2E),
        surface2 = Color(0xFF1C2942), text2 = Color(0xFFD3DCEC), muted = Color(0xFFA7B4CC),
        tint = Color(0xFF060A16), heroScene = 5,
    ),
    CwTheme(
        "Forest", "Pine green and lime",
        accent = Color(0xFFB9F27C), base = Color(0xFF08130F), surface = Color(0xFF12231C),
        surface2 = Color(0xFF1D3329), text2 = Color(0xFFD2E2D8), muted = Color(0xFFA9C2B4),
        tint = Color(0xFF06120E), heroScene = 7,
    ),
    CwTheme(
        "Sand", "Desert dusk and gold",
        accent = Color(0xFFFFD29A), base = Color(0xFF1A0F08), surface = Color(0xFF2A1A0F),
        surface2 = Color(0xFF3A2616), text2 = Color(0xFFE8DACB), muted = Color(0xFFCDB9A5),
        tint = Color(0xFF1C0E06), heroScene = 2,
    ),
)

fun themeByName(name: String): CwTheme = Themes.firstOrNull { it.name == name } ?: Themes[0]

val LocalCw = staticCompositionLocalOf { Themes[0] }

val DisplayFont: FontFamily = FontFamily.Serif
val BodyFont: FontFamily = FontFamily.SansSerif

val LiveRed = Color(0xFFE5484D)
