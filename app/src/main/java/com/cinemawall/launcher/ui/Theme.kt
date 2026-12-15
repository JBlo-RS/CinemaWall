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
    /** Preview palette used in Settings. */
    val heroScene: Int,
)

val Themes = listOf(
    CwTheme(
        "Cinema", "Pure jet black and crisp white (NexTV style)",
        accent = Color(0xFFFF7A3D), base = Color(0xFF000000), surface = Color(0xFF14151A),
        surface2 = Color(0xFF23252E), text2 = Color(0xFFD6DAE4), muted = Color(0xFF8F96A8),
        tint = Color(0xFF000000), heroScene = 5,
    ),
    CwTheme(
        "Ember", "Jet black and warm amber",
        accent = Color(0xFFFFA861), base = Color(0xFF000000), surface = Color(0xFF15131B),
        surface2 = Color(0xFF252130), text2 = Color(0xFFDAD5E4), muted = Color(0xFF9A93A8),
        tint = Color(0xFF000000), heroScene = 6,
    ),
    CwTheme(
        "Midnight", "Pure black and electric blue",
        accent = Color(0xFF6B8AFF), base = Color(0xFF000000), surface = Color(0xFF121622),
        surface2 = Color(0xFF1F263B), text2 = Color(0xFFD4DCEE), muted = Color(0xFF909DB8),
        tint = Color(0xFF000000), heroScene = 5,
    ),
    CwTheme(
        "Forest", "Pure black and crisp emerald",
        accent = Color(0xFF8BE87E), base = Color(0xFF000000), surface = Color(0xFF111B17),
        surface2 = Color(0xFF1D2D26), text2 = Color(0xFFD2E2D8), muted = Color(0xFF8FA89B),
        tint = Color(0xFF000000), heroScene = 7,
    ),
    CwTheme(
        "Sand", "Pure black and warm gold",
        accent = Color(0xFFFFCC80), base = Color(0xFF000000), surface = Color(0xFF1A1410),
        surface2 = Color(0xFF2B211A), text2 = Color(0xFFE5DACF), muted = Color(0xFFA89889),
        tint = Color(0xFF000000), heroScene = 2,
    ),
)

fun themeByName(name: String): CwTheme = Themes.firstOrNull { it.name == name } ?: Themes[0]

val LocalCw = staticCompositionLocalOf { Themes[0] }

val DisplayFont: FontFamily = FontFamily.SansSerif
val BodyFont: FontFamily = FontFamily.SansSerif

val LiveRed = Color(0xFFE50914)
