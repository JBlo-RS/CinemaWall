package com.cinemawall.launcher.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.cinemawall.launcher.data.Channel
import com.cinemawall.launcher.data.DisplayNames
import com.cinemawall.launcher.data.Programme

private val bottomFade = Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xEB000000))

/**
 * Nuvio-style portrait poster tile that smoothly expands to 2x width when
 * focused (revealing its widescreen backdrop) with a crisp white border and
 * zero overlap over the title caption underneath.
 */
@Composable
fun RankedPosterCard(
    rank: Int,
    title: String,
    posterUrl: String?,
    backdropUrl: String? = null,
    modifier: Modifier = Modifier,
    width: Dp = 154.dp,
    upTarget: FocusRequester? = null,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    val cleanTitle = DisplayNames.cleanTitle(title)
    var focused by remember { mutableStateOf(false) }
    val cardWidth by animateDpAsState(
        targetValue = if (focused) width * 2f else width,
        animationSpec = tween(durationMillis = 200),
        label = "rankedExpandWidth",
    )
    val cardHeight = width * 1.46f
    val shownArt = if (focused && !backdropUrl.isNullOrBlank()) backdropUrl else posterUrl

    Column(
        modifier.width(cardWidth).zIndex(if (focused) 2f else 0f),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(cardHeight)
                .focusProperties { if (upTarget != null) up = upTarget }
                .onFocusChanged { focused = it.isFocused }
                .tvFocusable(RoundedCornerShape(14.dp), scale = 1.0f, ring = true, onFocus = onFocus, onClick = onClick)
                .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(14.dp))
        ) {
            Artwork(shownArt, cleanTitle, Modifier.fillMaxSize())
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(9.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color(0xD9070B14))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(7.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text("#$rank", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
            }
        }
        Text(
            cleanTitle,
            color = if (focused) Color.White else Color(0xFFC4CAD8),
            fontSize = 13.5.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        )
    }
}

/**
 * Signature NexTV 16:9 widescreen ranked card ("#1", "#2", "#3"...) with clean
 * centered caption underneath.
 */
@Composable
fun RankedBackdropCard(
    rank: Int,
    title: String,
    imageUrl: String?,
    modifier: Modifier = Modifier,
    width: Dp = 264.dp,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    val cleanTitle = DisplayNames.cleanTitle(title)
    Column(
        modifier.width(width),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(width * 9f / 16f)
                .tvFocusable(RoundedCornerShape(12.dp), scale = 1.045f, onFocus = onFocus, onClick = onClick)
                .border(1.dp, Color(0x1EFFFFFF), RoundedCornerShape(12.dp))
        ) {
            Artwork(imageUrl, cleanTitle, Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        0f to Color(0xC8000000),
                        0.42f to Color(0x40000000),
                        1f to Color.Transparent,
                    )
                )
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xA6000000))
                )
            )
            Text(
                "#$rank",
                color = Color.White,
                fontSize = 42.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-1.5).sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 8.dp),
            )
        }
        Text(
            cleanTitle,
            color = Color(0xFFD0D4DE),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
    }
}

@Composable
fun ChannelCard(
    channel: Channel,
    programme: Programme?,
    now: Long,
    favourite: Boolean,
    modifier: Modifier = Modifier,
    width: Dp = 228.dp,
    onFocus: () -> Unit = {},
    onMenu: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val cleanName = DisplayNames.cleanChannel(channel.name)
    val quality = DisplayNames.qualityTag(channel.name)
    Box(
        modifier
            .width(width).height(width * 9f / 16f)
            .tvFocusable(RoundedCornerShape(12.dp), scale = 1.04f, onFocus = onFocus, onMenu = onMenu, onClick = onClick)
            .border(1.dp, Color(0x1EFFFFFF), RoundedCornerShape(12.dp))
    ) {
        Artwork(channel.logo, programme?.title ?: cleanName, Modifier.fillMaxSize(), logo = true)
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                Modifier.weight(1f, fill = false).clip(RoundedCornerShape(6.dp)).background(Color(0xC2000000))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    cleanName, color = Color.White, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (quality.isNotEmpty()) QualityBadge(quality)
                if (favourite) {
                    Icon(Icons.Filled.Star, "Favourite", tint = LocalCw.current.accent, modifier = Modifier.size(15.dp))
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(bottomFade)
                .padding(start = 12.dp, end = 12.dp, top = 22.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                programme?.title ?: DisplayNames.cleanGroup(channel.group).ifBlank { "Live" },
                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (programme != null) ProgressLine(programme.progress(now), Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun WideCard(
    title: String,
    subtitle: String?,
    art: String?,
    progress: Float?,
    modifier: Modifier = Modifier,
    width: Dp = 236.dp,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    val cleanTitle = DisplayNames.cleanTitle(title)
    Column(modifier.width(width), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(
            Modifier.fillMaxWidth().height(width * 9f / 16f)
                .tvFocusable(RoundedCornerShape(12.dp), scale = 1.04f, onFocus = onFocus, onClick = onClick)
                .border(1.dp, Color(0x1EFFFFFF), RoundedCornerShape(12.dp))
        ) {
            Artwork(art, cleanTitle, Modifier.fillMaxSize())
            if (progress != null) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 6.dp)) {
                    ProgressLine(progress, Modifier.fillMaxWidth())
                }
            }
        }
        Text(cleanTitle, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, color = LocalCw.current.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun PosterCard(
    title: String,
    poster: String?,
    badge: String?,
    modifier: Modifier = Modifier,
    width: Dp = 162.dp,
    showCaption: Boolean = true,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    val cleanTitle = DisplayNames.cleanTitle(title)
    val quality = DisplayNames.qualityTag(title)
    var focused by remember { mutableStateOf(false) }
    Column(modifier.width(width).zIndex(if (focused) 2f else 0f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            Modifier.fillMaxWidth().height(width * 1.48f)
                .onFocusChanged { focused = it.isFocused }
                .tvFocusable(RoundedCornerShape(14.dp), scale = 1.055f, onFocus = onFocus, onClick = onClick)
                .border(1.dp, Color(0x1EFFFFFF), RoundedCornerShape(14.dp))
        ) {
            Artwork(poster, cleanTitle, Modifier.fillMaxSize())
            if (poster.isNullOrBlank()) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xD9000000))))
                Text(
                    cleanTitle, color = Color.White, fontSize = 15.sp, fontFamily = DisplayFont, fontWeight = FontWeight.Bold,
                    lineHeight = 18.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterStart).padding(12.dp),
                )
            }
            if (quality.isNotEmpty()) {
                Box(Modifier.align(Alignment.TopEnd).padding(7.dp)) { QualityBadge(quality) }
            }
            if (!badge.isNullOrBlank()) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                        .background(Color(0xCC000000)).padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(badge, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        if (showCaption) {
            Text(
                cleanTitle, color = if (focused) Color.White else Color(0xFFC4CAD8), fontSize = 13.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
