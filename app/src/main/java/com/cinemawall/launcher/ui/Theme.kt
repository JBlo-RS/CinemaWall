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
        "Cinema", "Obsidian black and cinema crimson",
        accent = Color(0xFFFF4B5C), base = Color(0xFF0A0B0F), surface = Color(0xFF141620),
        surface2 = Color(0xFF1F2333), text2 = Color(0xFFDCE0EC), muted = Color(0xFF9AA3B8),
        tint = Color(0xFF07080C), heroScene = 5,
    ),
    CwTheme(
        "Ember", "Deep obsidian plum and warm amber",
        accent = Color(0xFFFFB37A), base = Color(0xFF0C0912), surface = Color(0xFF161120),
        surface2 = Color(0xFF241C33), text2 = Color(0xFFDAD2E4), muted = Color(0xFFA79CB8),
        tint = Color(0xFF08060D), heroScene = 6,
    ),
    CwTheme(
        "Midnight", "Deep navy and electric ice",
        accent = Color(0xFF66D1FF), base = Color(0xFF060A14), surface = Color(0xFF10182A),
        surface2 = Color(0xFF1A2740), text2 = Color(0xFFD4DEEE), muted = Color(0xFF98A8C4),
        tint = Color(0xFF050810), heroScene = 5,
    ),
    CwTheme(
        "Forest", "Dark emerald and crisp lime",
        accent = Color(0xFFB5F278), base = Color(0xFF07110E), surface = Color(0xFF101F19),
        surface2 = Color(0xFF1B3027), text2 = Color(0xFFD2E2D8), muted = Color(0xFF9AB5A6),
        tint = Color(0xFF050D0A), heroScene = 7,
    ),
    CwTheme(
        "Sand", "Espresso dark and warm gold",
        accent = Color(0xFFFFCF8B), base = Color(0xFF120B06), surface = Color(0xFF20140C),
        surface2 = Color(0xFF302014), text2 = Color(0xFFE8DACB), muted = Color(0xFFBFA994),
        tint = Color(0xFF0E0804), heroScene = 2,
    ),
)

fun themeByName(name: String): CwTheme = Themes.firstOrNull { it.name == name } ?: Themes[0]

val LocalCw = staticCompositionLocalOf { Themes[0] }

// Crisp modern geometric sans-serif like Netflix & NexTV
val DisplayFont: FontFamily = FontFamily.SansSerif
val BodyFont: FontFamily = FontFamily.SansSerif

val LiveRed = Color(0xFFE50914)
