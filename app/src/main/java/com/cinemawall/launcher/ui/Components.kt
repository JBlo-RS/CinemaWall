package com.cinemawall.launcher.ui

import android.view.KeyEvent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.cinemawall.launcher.data.AppEntry
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------
// Focus: subtle scale + crisp pure-white NexTV border ring when focused.
// ---------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tvFocusable(
    shape: Shape = RoundedCornerShape(12.dp),
    scale: Float = 1.045f,
    ring: Boolean = true,
    onFocus: () -> Unit = {},
    onMenu: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (focused) scale else 1f, animationSpec = tween(150), label = "focusScale")
    this
        .zIndex(if (focused) 2f else 0f)
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) onFocus()
        }
        .onPreviewKeyEvent {
            if (onMenu != null && it.type == KeyEventType.KeyDown &&
                it.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_MENU
            ) {
                if (it.nativeKeyEvent.repeatCount == 0) onMenu()
                true
            } else false
        }
        .graphicsLayer { scaleX = s; scaleY = s }
        .border(
            width = if (focused && ring) 2.5.dp else 0.dp,
            color = if (focused && ring) Color.White else Color.Transparent,
            shape = shape,
        )
        .clip(shape)
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            onLongClick = onMenu,
            onClick = onClick,
        )
}

val RowPad = PaddingValues(horizontal = 18.dp, vertical = 16.dp)

fun Modifier.bleed(): Modifier = this.layout { measurable, constraints ->
    val extra = 28.dp.roundToPx()
    val wide = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = wide))
    val w = (placeable.width - extra).coerceAtLeast(0)
    layout(w, placeable.height) { placeable.place(-extra / 2, 0) }
}

@Composable
fun AutoFocus(requester: FocusRequester, key: Any? = Unit) {
    LaunchedEffect(key) {
        delay(80)
        try { requester.requestFocus() } catch (_: Exception) {}
    }
}

// ---------------------------------------------------------------------------
// Artwork: pure dark gradient fallback + real imagery (no cartoon hills).
// ---------------------------------------------------------------------------

private val darkSwatches = listOf(
    Color(0xFF1A1D29) to Color(0xFF0A0B0F),
    Color(0xFF1F1826) to Color(0xFF0B090E),
    Color(0xFF16222B) to Color(0xFF080D11),
    Color(0xFF261A1A) to Color(0xFF0E0909),
    Color(0xFF182420) to Color(0xFF090E0C),
)

@Composable
fun DarkBackdropFallback(seed: String, modifier: Modifier = Modifier) {
    val idx = (seed.hashCode() and 0x7fffffff) % darkSwatches.size
    val (c1, c2) = darkSwatches[idx]
    Box(modifier.background(Brush.linearGradient(listOf(c1, c2))))
}

/** Kept only for the Settings theme preview cards. */
private class Palette(val sky: Long, val glow: Long, val sun: Long, val far: Long, val near: Long, val shape: Int)
private val palettes = listOf(
    Palette(0xFF1A1228, 0xFF53283D, 0xFFFFC085, 0xFF2B1B36, 0xFF100C18, 0),
    Palette(0xFF0A1229, 0xFF1C1C44, 0xFFFF5A8A, 0xFF141A3B, 0xFF070A18, 2),
    Palette(0xFF3A1D12, 0xFF6B351E, 0xFFFFD699, 0xFF2B160C, 0xFF140A06, 1),
    Palette(0xFF0D2235, 0xFF194263, 0xFFB8E2FF, 0xFF112C45, 0xFF081624, 3),
    Palette(0xFF0D261F, 0xFF1B4739, 0xFFD9F2B4, 0xFF102E24, 0xFF071712, 4),
    Palette(0xFF090E1C, 0xFF131D36, 0xFFCBD8F5, 0xFF182440, 0xFF0B1120, 0),
    Palette(0xFF240910, 0xFF521422, 0xFFFF9B6A, 0xFF380E16, 0xFF140508, 2),
    Palette(0xFF082426, 0xFF13484A, 0xFFE6E0C3, 0xFF0E3638, 0xFF06191A, 4),
)

@Composable
fun SceneArt(seed: String, modifier: Modifier = Modifier, scene: Int? = null) {
    val p = palettes[scene ?: ((seed.hashCode() and 0x7fffffff) % palettes.size)]
    Canvas(modifier) {
        val s = maxOf(size.width / 160f, size.height / 90f)
        translate((size.width - 160f * s) / 2f, (size.height - 90f * s) / 2f) {
            scale(s, s, pivot = Offset.Zero) {
                drawRect(Color(p.sky), size = Size(160f, 90f))
                drawRect(Color(p.glow), topLeft = Offset(0f, 34f), size = Size(160f, 30f))
                drawCircle(Color(p.sun), radius = 9f, center = Offset(80f, 28f))
            }
        }
    }
}

/** Poster / backdrop / logo over a sleek dark cinema gradient (zero cartoon scenery). */
@Composable
fun Artwork(url: String?, seed: String, modifier: Modifier = Modifier, logo: Boolean = false) {
    Box(modifier) {
        DarkBackdropFallback(seed, Modifier.fillMaxSize())
        if (!url.isNullOrBlank()) {
            if (logo) {
                Box(
                    Modifier.align(Alignment.Center).fillMaxHeight(0.60f).fillMaxWidth(0.60f)
                        .clip(RoundedCornerShape(10.dp)).background(Color(0x66000000)).padding(8.dp)
                ) {
                    AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            } else {
                AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// NexTV Frosted Glass Pills & Building Blocks
// ---------------------------------------------------------------------------

/** Compact translucent glass metadata badge (e.g. "My library", "8.4", "June 2024", "4K"). */
@Composable
fun GlassMetaPill(text: String, highlight: Boolean = false) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (highlight) Color(0x38FFFFFF) else Color(0x22FFFFFF))
            .border(1.dp, if (highlight) Color(0x4DFFFFFF) else Color(0x28FFFFFF), RoundedCornerShape(6.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text,
            color = if (highlight) Color.White else Color(0xFFE0E4EC),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** NexTV frosted-glass action pill (e.g. "▶ Play", "Add to my watchlist"). */
@Composable
fun GlassActionPill(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val cw = LocalCw.current
    var focused by remember { mutableStateOf(false) }
    val bg = if (focused) Color.White else Color(0x2EFFFFFF)
    val fg = if (focused) cw.base else Color.White
    Row(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(50), scale = 1.04f, ring = false, onClick = onClick)
            .background(bg)
            .border(1.dp, if (focused) Color.White else Color(0x33FFFFFF), RoundedCornerShape(50))
            .height(42.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
        Text(label, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun AppTile(app: AppEntry, width: Dp, modifier: Modifier = Modifier) {
    val cw = LocalCw.current
    val h = width * 9f / 16f
    Box(
        modifier.width(width).height(h).clip(RoundedCornerShape(12.dp)).background(cw.surface2),
        contentAlignment = Alignment.Center,
    ) {
        when {
            app.banner != null -> Image(app.banner, app.label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            app.icon != null -> Image(app.icon, app.label, Modifier.size(h * 0.62f))
            else -> Text(app.label.take(1), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun Pill(
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    icon: ImageVector? = null,
    onMenu: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val cw = LocalCw.current
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> Color.White
        primary -> Color(0xE6FFFFFF)
        else -> Color(0x28FFFFFF)
    }
    val fg = if (focused || primary) Color.Black else Color.White
    Row(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(50), scale = 1.04f, ring = false, onMenu = onMenu, onClick = onClick)
            .background(bg)
            .border(1.dp, if (focused) Color.White else Color(0x2EFFFFFF), RoundedCornerShape(50))
            .height(42.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
        Text(label, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> Color.White
        selected -> Color(0x2FFFFFFF)
        else -> Color.Transparent
    }
    val fg = when {
        focused -> Color.Black
        selected -> Color.White
        else -> Color(0xFFA0A6B8)
    }
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(50), scale = 1.04f, ring = false, onClick = onClick)
            .background(bg)
            .border(1.dp, if (selected && !focused) Color(0x40FFFFFF) else if (focused) Color.White else Color(0x1EFFFFFF), RoundedCornerShape(50))
            .height(34.dp)
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, color: Color = Color.White) {
    Box(modifier.height(3.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x33FFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(color))
    }
}

@Composable
fun LiveBadge(text: String = "LIVE") {
    Box(Modifier.clip(RoundedCornerShape(5.dp)).background(LiveRed).padding(horizontal = 7.dp, vertical = 2.dp)) {
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp)
    }
}

@Composable
fun QualityBadge(text: String) {
    GlassMetaPill(text, highlight = text == "4K" || text == "HEVC")
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = Color(0xFFE6E9F0), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp)
}

@Composable
fun Eyebrow(text: String, color: Color = LocalCw.current.accent) {
    Text(
        text.uppercase(), color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        letterSpacing = 1.6.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun rememberNow(periodMs: Long = 15_000L): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(periodMs)
            value = System.currentTimeMillis()
        }
    }
    return now
}

private val clockFormat = SimpleDateFormat("HH:mm", Locale.UK)
fun clock(ms: Long): String = clockFormat.format(Date(ms))

// ---------------------------------------------------------------------------
// Full-Bleed NexTV Shell with Whisper-Thin Floating Left Icon Rail
// ---------------------------------------------------------------------------

enum class Tab(val label: String) {
    Home("Home"), Live("Live TV"), Movies("Movies"), Series("Series"), Ask("Ask AI"), Apps("Apps")
}

private enum class RailGlyph { Home, Live, Movies, Series, Ask, Apps, Search, Settings }

@Composable
private fun RailIcon(glyph: RailGlyph, tint: Color) {
    when (glyph) {
        RailGlyph.Home -> Icon(Icons.Filled.Home, null, tint = tint, modifier = Modifier.size(20.dp))
        RailGlyph.Search -> Icon(Icons.Filled.Search, null, tint = tint, modifier = Modifier.size(20.dp))
        RailGlyph.Settings -> Icon(Icons.Filled.Settings, null, tint = tint, modifier = Modifier.size(20.dp))
        RailGlyph.Live -> Canvas(Modifier.size(19.dp)) {
            val s = Stroke(width = 1.9.dp.toPx())
            drawRoundRect(tint, Offset(1.dp.toPx(), 3.dp.toPx()), Size(size.width - 2.dp.toPx(), size.height - 8.dp.toPx()), CornerRadius(3.dp.toPx()), style = s)
            drawLine(tint, Offset(6.dp.toPx(), size.height - 2.dp.toPx()), Offset(size.width - 6.dp.toPx(), size.height - 2.dp.toPx()), strokeWidth = 1.9.dp.toPx())
            drawCircle(tint, radius = 2.dp.toPx(), center = Offset(size.width / 2f, size.height / 2f - 1.dp.toPx()))
        }
        RailGlyph.Movies -> Canvas(Modifier.size(19.dp)) {
            val s = Stroke(width = 1.8.dp.toPx())
            drawRoundRect(tint, Offset(2.dp.toPx(), 2.dp.toPx()), Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()), CornerRadius(3.dp.toPx()), style = s)
            val tri = Path().apply {
                moveTo(8.dp.toPx(), 6.dp.toPx())
                lineTo(14.dp.toPx(), 9.5.dp.toPx())
                lineTo(8.dp.toPx(), 13.dp.toPx())
                close()
            }
            drawPath(tri, tint)
        }
        RailGlyph.Series -> Canvas(Modifier.size(19.dp)) {
            val s = Stroke(width = 1.8.dp.toPx())
            drawRoundRect(tint, Offset(2.dp.toPx(), 5.dp.toPx()), Size(size.width - 6.dp.toPx(), size.height - 7.dp.toPx()), CornerRadius(2.5.dp.toPx()), style = s)
            drawLine(tint, Offset(5.dp.toPx(), 2.5.dp.toPx()), Offset(size.width - 2.dp.toPx(), 2.5.dp.toPx()), strokeWidth = 1.7.dp.toPx())
            drawLine(tint, Offset(size.width - 2.dp.toPx(), 2.5.dp.toPx()), Offset(size.width - 2.dp.toPx(), size.height - 5.dp.toPx()), strokeWidth = 1.7.dp.toPx())
        }
        RailGlyph.Ask -> Canvas(Modifier.size(19.dp)) {
            val cx = size.width / 2f; val cy = size.height / 2f
            val r = size.width * 0.44f; val m = r * 0.28f
            val p = Path().apply {
                moveTo(cx, cy - r)
                quadraticTo(cx + m, cy - m, cx + r, cy)
                quadraticTo(cx + m, cy + m, cx, cy + r)
                quadraticTo(cx - m, cy + m, cx - r, cy)
                quadraticTo(cx - m, cy - m, cx, cy - r)
                close()
            }
            drawPath(p, tint)
        }
        RailGlyph.Apps -> Canvas(Modifier.size(18.dp)) {
            val g = 2.4.dp.toPx()
            val w = (size.width - g * 3) / 2f
            val cr = CornerRadius(2.dp.toPx())
            drawRoundRect(tint, Offset(g, g), Size(w, w), cr)
            drawRoundRect(tint, Offset(g * 2 + w, g), Size(w, w), cr)
            drawRoundRect(tint, Offset(g, g * 2 + w), Size(w, w), cr)
            drawRoundRect(tint, Offset(g * 2 + w, g * 2 + w), Size(w, w), cr)
        }
    }
}

/**
 * True full-bleed NexTV shell: artwork fills 100% of the screen behind a
 * whisper-thin floating left icon rail that expands cleanly only when focused.
 */
@Composable
fun AppShell(
    current: Tab?,
    onTab: (Tab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    showClock: Boolean = true,
    content: @Composable () -> Unit,
) {
    val cw = LocalCw.current
    val now = rememberNow()
    var railExpanded by remember { mutableStateOf(false) }
    val railWidth by animateDpAsState(if (railExpanded) 196.dp else 62.dp, label = "railW")

    Box(Modifier.fillMaxSize().background(cw.base)) {
        // Full-bleed content spans 100% edge-to-edge
        content()

        // Subtle floating clock in top-right
        if (showClock) {
            Text(
                clock(now),
                color = Color(0xCCFFFFFF),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = 32.dp),
            )
        }

        // Whisper-thin transparent rail (expands into frosted glass only when focused)
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(railWidth)
                .background(
                    if (railExpanded) Brush.horizontalGradient(listOf(Color(0xF5050508), Color(0xE00A0B10)))
                    else Brush.horizontalGradient(listOf(Color(0xB8000000), Color.Transparent))
                )
                .onFocusChanged { railExpanded = it.hasFocus }
                .padding(vertical = 26.dp, horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            RailItem(RailGlyph.Search, "Search", selected = false, expanded = railExpanded, onClick = onSearch)
            RailItem(RailGlyph.Ask, "Ask AI", selected = current == Tab.Ask, expanded = railExpanded) { onTab(Tab.Ask) }
            Spacer(Modifier.height(8.dp))
            RailItem(RailGlyph.Home, "Home", selected = current == Tab.Home, expanded = railExpanded) { onTab(Tab.Home) }
            RailItem(RailGlyph.Live, "Live TV", selected = current == Tab.Live, expanded = railExpanded) { onTab(Tab.Live) }
            RailItem(RailGlyph.Movies, "Movies", selected = current == Tab.Movies, expanded = railExpanded) { onTab(Tab.Movies) }
            RailItem(RailGlyph.Series, "Series", selected = current == Tab.Series, expanded = railExpanded) { onTab(Tab.Series) }
            RailItem(RailGlyph.Apps, "Apps", selected = current == Tab.Apps, expanded = railExpanded) { onTab(Tab.Apps) }
            Spacer(Modifier.weight(1f))
            RailItem(RailGlyph.Settings, "Settings", selected = false, expanded = railExpanded, onClick = onSettings)
        }
    }
}

@Composable
private fun RailItem(
    glyph: RailGlyph,
    label: String,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val cw = LocalCw.current
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> Color.White
        selected -> Color(0x22FFFFFF)
        else -> Color.Transparent
    }
    val fg = when {
        focused -> Color.Black
        selected -> Color.White
        else -> Color(0xFF888F9E)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(10.dp), scale = 1.03f, ring = false, onClick = onClick)
            .background(bg)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(2.5.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(if (selected && !focused) cw.accent else Color.Transparent))
        RailIcon(glyph, fg)
        if (expanded) {
            Text(
                label, color = fg, fontSize = 14.sp,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun EmptyNote(title: String, body: String, modifier: Modifier = Modifier) {
    val cw = LocalCw.current
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(cw.surface)
            .border(1.dp, Color(0x18FFFFFF), RoundedCornerShape(16.dp))
            .padding(26.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Text(body, color = cw.muted, fontSize = 14.sp)
    }
}

// ---------------------------------------------------------------------------
// Row focus memory
// ---------------------------------------------------------------------------

class RowFocus(initial: Int = 0) {
    var last = initial
    private val reqs = HashMap<Int, FocusRequester>()
    fun requester(index: Int): FocusRequester = reqs.getOrPut(index) { FocusRequester() }

    /**
     * Where focus lands when it moves into the row: the tile last used. If that
     * tile isn't drawn yet, the drawn tile nearest to it (not an arbitrary one,
     * which sent Back to the first or last tile).
     */
    fun entry(): FocusRequester =
        reqs[last] ?: reqs.keys.minByOrNull { kotlin.math.abs(it - last) }?.let { reqs[it] } ?: FocusRequester.Default
}

/** [initial] is the tile focus should come back to (e.g. the one opened before Back). */
@Composable
fun rememberRowFocus(initial: Int = 0): RowFocus = remember { RowFocus(initial) }

@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.rowFocusGroup(rf: RowFocus): Modifier =
    this.focusGroup().focusProperties { enter = { rf.entry() } }

fun Modifier.rowFocusItem(rf: RowFocus, index: Int): Modifier =
    this.onFocusChanged { if (it.isFocused) rf.last = index }
        .focusRequester(rf.requester(index))

/** A scroll behaviour that never auto-scrolls to the focused item (rows that scroll themselves). */
@androidx.compose.foundation.ExperimentalFoundationApi
val NoAutoScroll = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}
