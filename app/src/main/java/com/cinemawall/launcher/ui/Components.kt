package com.cinemawall.launcher.ui

import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.PaddingValues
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
// Focus: every selectable thing grows a little and gets a white ring when the
// remote lands on it. The Menu button (≡) opens extra options where offered.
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
                // Act once per press; a held button repeats KeyDown many times.
                if (it.nativeKeyEvent.repeatCount == 0) onMenu()
                true
            } else false
        }
        .graphicsLayer { scaleX = s; scaleY = s }
        .border(
            width = if (focused && ring) 3.dp else 0.dp,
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

/**
 * Room around a row's items so a focused tile can grow and show its full
 * ring without being cut off at the row's edge.
 */
val RowPad = PaddingValues(horizontal = 14.dp, vertical = 10.dp)

/**
 * Lets a row draw [RowPad] beyond its own edges, so its tiles still line up
 * with the headings above them.
 */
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
// Artwork: real images when the provider has them; otherwise a drawn scene
// (same style as the mockups) picked from the title, so nothing is ever blank.
// ---------------------------------------------------------------------------

private class Palette(val sky: Long, val glow: Long, val sun: Long, val far: Long, val near: Long, val shape: Int)

private val palettes = listOf(
    Palette(0xFF2B1D3A, 0xFF8A4A52, 0xFFFFD29A, 0xFF4A2C4F, 0xFF1C1426, 0), // dusk mountains
    Palette(0xFF0F1A3A, 0xFF2A2554, 0xFFFF5FA2, 0xFF1F2450, 0xFF0B0F24, 2), // neon city
    Palette(0xFFF2B36B, 0xFFF4C384, 0xFFFFF1D6, 0xFFD9824A, 0xFFA4532E, 1), // desert
    Palette(0xFF8FD0E8, 0xFFB3E0EE, 0xFFFFFFFF, 0xFF2F7FA6, 0xFF1C5A7D, 3), // ocean
    Palette(0xFFC6DBC0, 0xFFDAE7CC, 0xFFF6E7B0, 0xFF3D6B4F, 0xFF23402F, 4), // forest day
    Palette(0xFF0B1426, 0xFF132038, 0xFFE9EEF7, 0xFF22324F, 0xFF111A2E, 0), // night
    Palette(0xFF3A0D14, 0xFF712030, 0xFFF6B26B, 0xFF5A1A1F, 0xFF24080C, 2), // crimson city
    Palette(0xFF0D3B3A, 0xFF1E655F, 0xFFF2E9C9, 0xFF145A52, 0xFF0A2A28, 4), // teal woods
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
                    Modifier.align(Alignment.Center).fillMaxHeight(0.62f).fillMaxWidth(0.62f)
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
        else -> Color(0x1FFFFFFF)
    }
    val fg = if (focused || primary) cw.base else Color.White
    Row(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(50), scale = 1.05f, ring = false, onMenu = onMenu, onClick = onClick)
            .background(bg)
            .height(46.dp)
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Text(label, color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cw = LocalCw.current
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> cw.accent
        selected -> Color.White
        else -> Color.Transparent
    }
    val fg = if (focused || selected) cw.base else Color.White
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(50), scale = 1.05f, ring = false, onClick = onClick)
            .background(bg)
            .border(1.dp, if (selected || focused) Color.Transparent else Color(0x38FFFFFF), RoundedCornerShape(50))
            .height(36.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, color: Color = LocalCw.current.accent) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x40FFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(color))
    }
}

@Composable
fun LiveBadge(text: String = "LIVE") {
    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(LiveRed).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalCw.current.text2, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
fun Eyebrow(text: String, color: Color = LocalCw.current.accent) {
    Text(
        text.uppercase(), color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        letterSpacing = 2.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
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
// Top bar shared by the main screens
// ---------------------------------------------------------------------------

enum class Tab(val label: String) { Home("Home"), Live("Live TV"), Movies("Movies"), Series("Series"), Ask("Ask AI"), Apps("Apps") }

@Composable
fun TopBar(
    current: Tab?,
    onTab: (Tab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    firstTabFocus: FocusRequester? = null,
) {
    val cw = LocalCw.current
    val now = rememberNow()
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Tab.entries.forEach { t ->
                val selected = t == current
                var focused by remember { mutableStateOf(false) }
                val m = if (t == current && firstTabFocus != null) Modifier.focusRequesterSafe(firstTabFocus) else Modifier
                Box(
                    m.onFocusChanged { focused = it.isFocused }
                        .tvFocusable(RoundedCornerShape(50), scale = 1.04f, ring = false) { onTab(t) }
                        .background(
                            when {
                                focused -> Color.White
                                selected -> Color(0x29FFFFFF)
                                else -> Color.Transparent
                            }
                        )
                        .padding(horizontal = 18.dp, vertical = 9.dp)
                ) {
                    Text(
                        t.label, fontSize = 16.sp,
                        color = if (focused) cw.base else if (selected) Color.White else cw.text2,
                        fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        IconButtonTv(Icons.Filled.Search, "Search", onSearch)
        Spacer(Modifier.width(8.dp))
        IconButtonTv(Icons.Filled.Settings, "Settings", onSettings)
        Spacer(Modifier.width(18.dp))
        Text(clock(now), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    }
}

fun Modifier.focusRequesterSafe(r: FocusRequester): Modifier = this.focusRequester(r)

@Composable
fun IconButtonTv(icon: ImageVector, label: String, onClick: () -> Unit) {
    val cw = LocalCw.current
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.onFocusChanged { focused = it.isFocused }
            .tvFocusable(CircleShape, scale = 1.1f, ring = false, onClick = onClick)
            .background(if (focused) Color.White else Color.Transparent)
            .size(42.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = if (focused) cw.base else cw.text2, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun EmptyNote(title: String, body: String, modifier: Modifier = Modifier) {
    val cw = LocalCw.current
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(cw.surface).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(body, color = cw.muted, fontSize = 15.sp)
    }
}

// ---------------------------------------------------------------------------
// Row focus memory
// ---------------------------------------------------------------------------
// Keeps focus on the tile you last used, so coming back to a row (e.g. from
// the guide above) returns to that tile instead of the nearest one. Written
// without the newer Modifier.focusRestorer(), which isn't in Compose 1.7.
class RowFocus {
    var last = 0
    private val reqs = HashMap<Int, FocusRequester>()
    fun requester(index: Int): FocusRequester = reqs.getOrPut(index) { FocusRequester() }
    fun entry(): FocusRequester = reqs[last] ?: reqs.values.firstOrNull() ?: FocusRequester.Default
}

@Composable
fun rememberRowFocus(): RowFocus = remember { RowFocus() }

/** Put on a LazyRow: when focus enters the row, it goes to the last-used tile. */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.rowFocusGroup(rf: RowFocus): Modifier =
    this.focusGroup().focusProperties { enter = { rf.entry() } }

/** Put on each tile in the row (with its index). */
fun Modifier.rowFocusItem(rf: RowFocus, index: Int): Modifier =
    this.onFocusChanged { if (it.isFocused) rf.last = index }
        .focusRequester(rf.requester(index))
