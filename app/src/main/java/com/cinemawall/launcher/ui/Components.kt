package com.cinemawall.launcher.ui

import android.view.KeyEvent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.shape.CircleShape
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
import coil.compose.AsyncImage
import com.cinemawall.launcher.data.AppEntry
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------
// Focus: every selectable thing scales up smoothly and gets a crisp white
// cinema ring when the remote lands on it. Menu (≡) opens extra options.
// ---------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tvFocusable(
    shape: Shape = RoundedCornerShape(14.dp),
    scale: Float = 1.06f,
    ring: Boolean = true,
    onFocus: () -> Unit = {},
    onMenu: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (focused) scale else 1f, label = "focusScale")
    this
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

/** Room around a row's items so a focused tile can grow without clipping. */
val RowPad = PaddingValues(horizontal = 14.dp, vertical = 10.dp)

/** Lets a row draw [RowPad] beyond its own edges so tiles line up with headings. */
fun Modifier.bleed(): Modifier = this.layout { measurable, constraints ->
    val extra = 28.dp.roundToPx()
    val wide = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = wide))
    val w = (placeable.width - extra).coerceAtLeast(0)
    layout(w, placeable.height) { placeable.place(-extra / 2, 0) }
}

/** Puts the remote's focus on this item when a screen opens. */
@Composable
fun AutoFocus(requester: FocusRequester, key: Any? = Unit) {
    LaunchedEffect(key) {
        delay(80)
        try { requester.requestFocus() } catch (_: Exception) {}
    }
}

// ---------------------------------------------------------------------------
// Artwork: real images when available; otherwise a rich dark atmospheric scene.
// ---------------------------------------------------------------------------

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

fun sceneFor(seed: String): Int = (seed.hashCode() and 0x7fffffff) % palettes.size

private fun shapePath(shape: Int, far: Boolean): Path = Path().apply {
    fun poly(vararg p: Float) {
        moveTo(0f, 90f)
        var i = 0
        while (i < p.size) { lineTo(p[i], p[i + 1]); i += 2 }
        lineTo(160f, 90f); close()
    }
    when (shape) {
        0 -> if (far) poly(0f, 60f, 28f, 38f, 50f, 52f, 78f, 26f, 108f, 50f, 130f, 40f, 160f, 56f)
        else poly(0f, 72f, 36f, 56f, 66f, 68f, 98f, 54f, 160f, 70f)
        1 -> {
            moveTo(0f, 90f)
            if (far) { lineTo(0f, 62f); quadraticTo(40f, 44f, 80f, 58f); quadraticTo(120f, 72f, 160f, 54f) }
            else { lineTo(0f, 74f); quadraticTo(50f, 60f, 100f, 72f); quadraticTo(140f, 80f, 160f, 68f) }
            lineTo(160f, 90f); close()
        }
        2 -> if (far) poly(
            0f, 58f, 12f, 58f, 12f, 44f, 22f, 44f, 22f, 52f, 34f, 52f, 34f, 36f, 44f, 36f, 44f, 50f, 58f, 50f,
            58f, 40f, 70f, 40f, 70f, 56f, 84f, 56f, 84f, 30f, 94f, 30f, 94f, 48f, 108f, 48f, 108f, 42f, 120f, 42f,
            120f, 54f, 134f, 54f, 134f, 38f, 146f, 38f, 146f, 50f, 160f, 50f,
        ) else poly(
            0f, 70f, 20f, 70f, 20f, 62f, 38f, 62f, 38f, 72f, 60f, 72f, 60f, 64f, 82f, 64f, 82f, 74f, 104f, 74f,
            104f, 60f, 126f, 60f, 126f, 70f, 146f, 70f, 146f, 66f, 160f, 66f,
        )
        3 -> if (far) poly(0f, 60f, 160f, 60f) else {
            moveTo(0f, 90f); lineTo(0f, 70f)
            var x = 0f
            while (x < 160f) { quadraticTo(x + 10f, 66f, x + 20f, 70f); quadraticTo(x + 30f, 74f, x + 40f, 70f); x += 40f }
            lineTo(160f, 90f); close()
        }
        else -> if (far) {
            val pts = ArrayList<Float>()
            var x = 0f
            var up = true
            pts.add(0f); pts.add(66f)
            while (x < 160f) { x += 8f; pts.add(x); pts.add(if (up) 44f + (x % 3f) * 3f else 66f); up = !up }
            poly(*pts.toFloatArray())
        } else {
            moveTo(0f, 90f); lineTo(0f, 78f); quadraticTo(80f, 66f, 160f, 78f); lineTo(160f, 90f); close()
        }
    }
}

@Composable
fun SceneArt(seed: String, modifier: Modifier = Modifier, scene: Int? = null) {
    val p = palettes[scene ?: sceneFor(seed)]
    val h = (seed.hashCode() ushr 3)
    val sunX = 24f + (h % 112)
    val sunY = 22f + ((h / 112) % 20)
    val far = remember(p.shape) { shapePath(p.shape, true) }
    val near = remember(p.shape) { shapePath(p.shape, false) }
    Canvas(modifier) {
        val s = maxOf(size.width / 160f, size.height / 90f)
        val dx = (size.width - 160f * s) / 2f
        val dy = (size.height - 90f * s) / 2f
        translate(dx, dy) {
            scale(s, s, pivot = Offset.Zero) {
                drawRect(Color(p.sky), size = Size(160f, 90f))
                drawRect(Color(p.glow), topLeft = Offset(0f, 34f), size = Size(160f, 30f))
                drawCircle(Color(p.sun), radius = 9f, center = Offset(sunX, sunY))
                drawPath(far, Color(p.far))
                drawPath(near, Color(p.near))
            }
        }
    }
}

/** Poster / thumbnail: the provider's image over a drawn scene. */
@Composable
fun Artwork(url: String?, seed: String, modifier: Modifier = Modifier, logo: Boolean = false, scene: Int? = null) {
    Box(modifier) {
        SceneArt(seed, Modifier.fillMaxSize(), scene)
        if (!url.isNullOrBlank()) {
            if (logo) {
                Box(
                    Modifier.align(Alignment.Center).fillMaxHeight(0.60f).fillMaxWidth(0.60f)
                        .clip(RoundedCornerShape(12.dp)).background(Color(0x99000000)).padding(10.dp)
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
// Small building blocks
// ---------------------------------------------------------------------------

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
        focused -> cw.accent
        primary -> Color.White
        else -> Color(0x26FFFFFF)
    }
    val fg = when {
        focused -> Color.White
        primary -> cw.base
        else -> Color.White
    }
    Row(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(50), scale = 1.05f, ring = false, onMenu = onMenu, onClick = onClick)
            .background(bg)
            .height(44.dp)
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Text(label, color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cw = LocalCw.current
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> cw.accent
        selected -> Color.White
        else -> Color(0x18FFFFFF)
    }
    val fg = when {
        focused -> Color.White
        selected -> cw.base
        else -> cw.text2
    }
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(50), scale = 1.05f, ring = false, onClick = onClick)
            .background(bg)
            .border(1.dp, if (selected || focused) Color.Transparent else Color(0x24FFFFFF), RoundedCornerShape(50))
            .height(36.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, color: Color = LocalCw.current.accent) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x38FFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(color))
    }
}

@Composable
fun LiveBadge(text: String = "LIVE") {
    Box(Modifier.clip(RoundedCornerShape(5.dp)).background(LiveRed).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
    }
}

@Composable
fun QualityBadge(text: String) {
    val cw = LocalCw.current
    val highlight = text == "4K" || text == "HEVC"
    Box(
        Modifier.clip(RoundedCornerShape(5.dp))
            .background(if (highlight) cw.accent.copy(alpha = 0.22f) else Color(0x29FFFFFF))
            .border(1.dp, if (highlight) cw.accent.copy(alpha = 0.55f) else Color(0x33FFFFFF), RoundedCornerShape(5.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text,
            color = if (highlight) cw.accent else Color.White,
            fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp)
}

@Composable
fun Eyebrow(text: String, color: Color = LocalCw.current.accent) {
    Text(
        text.uppercase(), color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        letterSpacing = 1.8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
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
// Netflix / NexTV-style Left Navigation Rail + Clock pill
// ---------------------------------------------------------------------------

enum class Tab(val label: String) {
    Home("Home"), Live("Live TV"), Movies("Movies"), Series("Series"), Ask("Ask AI"), Apps("Apps")
}

private enum class RailGlyph { Home, Live, Movies, Series, Ask, Apps, Search, Settings }

@Composable
private fun RailIcon(glyph: RailGlyph, tint: Color) {
    when (glyph) {
        RailGlyph.Home -> Icon(Icons.Filled.Home, null, tint = tint, modifier = Modifier.size(21.dp))
        RailGlyph.Search -> Icon(Icons.Filled.Search, null, tint = tint, modifier = Modifier.size(21.dp))
        RailGlyph.Settings -> Icon(Icons.Filled.Settings, null, tint = tint, modifier = Modifier.size(21.dp))
        RailGlyph.Live -> Canvas(Modifier.size(20.dp)) {
            val s = Stroke(width = 2.dp.toPx())
            drawRoundRect(tint, Offset(1.dp.toPx(), 3.dp.toPx()), Size(size.width - 2.dp.toPx(), size.height - 8.dp.toPx()), CornerRadius(3.dp.toPx()), style = s)
            drawLine(tint, Offset(6.dp.toPx(), size.height - 2.dp.toPx()), Offset(size.width - 6.dp.toPx(), size.height - 2.dp.toPx()), strokeWidth = 2.dp.toPx())
            drawCircle(tint, radius = 2.2.dp.toPx(), center = Offset(size.width / 2f, size.height / 2f - 1.dp.toPx()))
        }
        RailGlyph.Movies -> Canvas(Modifier.size(20.dp)) {
            val s = Stroke(width = 1.9.dp.toPx())
            drawRoundRect(tint, Offset(2.dp.toPx(), 2.dp.toPx()), Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()), CornerRadius(3.dp.toPx()), style = s)
            val tri = Path().apply {
                moveTo(8.dp.toPx(), 6.5.dp.toPx())
                lineTo(14.5.dp.toPx(), 10.dp.toPx())
                lineTo(8.dp.toPx(), 13.5.dp.toPx())
                close()
            }
            drawPath(tri, tint)
        }
        RailGlyph.Series -> Canvas(Modifier.size(20.dp)) {
            val s = Stroke(width = 1.9.dp.toPx())
            drawRoundRect(tint, Offset(2.dp.toPx(), 5.dp.toPx()), Size(size.width - 6.dp.toPx(), size.height - 7.dp.toPx()), CornerRadius(2.5.dp.toPx()), style = s)
            drawLine(tint, Offset(5.dp.toPx(), 2.5.dp.toPx()), Offset(size.width - 2.dp.toPx(), 2.5.dp.toPx()), strokeWidth = 1.8.dp.toPx())
            drawLine(tint, Offset(size.width - 2.dp.toPx(), 2.5.dp.toPx()), Offset(size.width - 2.dp.toPx(), size.height - 5.dp.toPx()), strokeWidth = 1.8.dp.toPx())
        }
        RailGlyph.Ask -> Canvas(Modifier.size(20.dp)) {
            // Crisp 4-point AI sparkle
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = size.width * 0.45f
            val m = r * 0.28f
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
        RailGlyph.Apps -> Canvas(Modifier.size(19.dp)) {
            val g = 2.5.dp.toPx()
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
 * Full-screen Netflix / NexTV shell: collapsible left navigation rail +
 * floating top-right clock pill over full-bleed content.
 */
@Composable
fun AppShell(
    current: Tab?,
    onTab: (Tab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    content: @Composable () -> Unit,
) {
    val cw = LocalCw.current
    val now = rememberNow()
    var railExpanded by remember { mutableStateOf(false) }
    val railWidth by animateDpAsState(if (railExpanded) 204.dp else 74.dp, label = "railW")

    Box(Modifier.fillMaxSize().background(cw.base)) {
        // Content sits to the right of the collapsed 74.dp rail so it never jumps when the rail expands
        Box(Modifier.fillMaxSize().padding(start = 74.dp)) {
            content()
        }

        // Translucent clock pill in the top-right
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 36.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0x990A0B10))
                .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(999.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Text(clock(now), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }

        // Left navigation rail (overlays cleanly when expanded on focus)
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(railWidth)
                .background(if (railExpanded) Color(0xF208090E) else Color(0xCC08090E))
                .onFocusChanged { railExpanded = it.hasFocus }
                .padding(vertical = 26.dp, horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Brand mark
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(cw.accent), contentAlignment = Alignment.Center) {
                    Text("C", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                }
                if (railExpanded) {
                    Text("Cinema Wall", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            Spacer(Modifier.height(14.dp))

            RailItem(RailGlyph.Search, "Search", selected = false, expanded = railExpanded, onClick = onSearch)
            RailItem(RailGlyph.Ask, "Ask AI", selected = current == Tab.Ask, expanded = railExpanded) { onTab(Tab.Ask) }

            Spacer(Modifier.height(6.dp))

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
        focused -> cw.base
        selected -> Color.White
        else -> cw.muted
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(12.dp), scale = 1.03f, ring = false, onClick = onClick)
            .background(bg)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(3.dp).height(20.dp).clip(RoundedCornerShape(2.dp)).background(if (selected && !focused) cw.accent else Color.Transparent))
        RailIcon(glyph, fg)
        if (expanded) {
            Text(
                label, color = fg, fontSize = 15.sp,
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
        modifier.clip(RoundedCornerShape(18.dp)).background(cw.surface)
            .border(1.dp, Color(0x16FFFFFF), RoundedCornerShape(18.dp))
            .padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(body, color = cw.muted, fontSize = 15.sp)
    }
}

// ---------------------------------------------------------------------------
// Row focus memory
// ---------------------------------------------------------------------------

class RowFocus {
    var last = 0
    private val reqs = HashMap<Int, FocusRequester>()
    fun requester(index: Int): FocusRequester = reqs.getOrPut(index) { FocusRequester() }
    fun entry(): FocusRequester = reqs[last] ?: reqs.values.firstOrNull() ?: FocusRequester.Default
}

@Composable
fun rememberRowFocus(): RowFocus = remember { RowFocus() }

@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.rowFocusGroup(rf: RowFocus): Modifier =
    this.focusGroup().focusProperties { enter = { rf.entry() } }

fun Modifier.rowFocusItem(rf: RowFocus, index: Int): Modifier =
    this.onFocusChanged { if (it.isFocused) rf.last = index }
        .focusRequester(rf.requester(index))
