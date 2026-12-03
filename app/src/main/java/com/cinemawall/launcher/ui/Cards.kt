package com.cinemawall.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemawall.launcher.data.Channel
import com.cinemawall.launcher.data.Programme

private val bottomFade = Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xD90A0610))

@Composable
fun ChannelCard(
    channel: Channel,
    programme: Programme?,
    now: Long,
    favourite: Boolean,
    modifier: Modifier = Modifier,
    width: Dp = 212.dp,
    onFocus: () -> Unit = {},
    onMenu: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .width(width).height(width * 9f / 16f)
            .tvFocusable(RoundedCornerShape(14.dp), onFocus = onFocus, onMenu = onMenu, onClick = onClick)
    ) {
        Artwork(channel.logo, programme?.title ?: channel.name, Modifier.fillMaxSize(), logo = true)
        Box(
            Modifier.padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xB80A0610))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                "${channel.number} · ${channel.name}", color = Color.White, fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (favourite) {
            Icon(
                Icons.Filled.Star, "Favourite", tint = LocalCw.current.accent,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp),
            )
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(bottomFade)
                .padding(start = 12.dp, end = 12.dp, top = 22.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                programme?.title ?: channel.group.ifBlank { "Live" }, color = Color.White, fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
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
    width: Dp = 212.dp,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    Column(modifier.width(width), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth().height(width * 9f / 16f)
                .tvFocusable(RoundedCornerShape(14.dp), onFocus = onFocus, onClick = onClick)
        ) {
            Artwork(art, title, Modifier.fillMaxSize())
            if (progress != null) {
                ProgressLine(progress, Modifier.align(Alignment.BottomStart).fillMaxWidth())
            }
        }
        Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) {
            Text(subtitle, color = LocalCw.current.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun PosterCard(
    title: String,
    poster: String?,
    badge: String?,
    modifier: Modifier = Modifier,
    width: Dp = 124.dp,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    Box(
        modifier.width(width).height(width * 1.5f)
            .tvFocusable(RoundedCornerShape(12.dp), onFocus = onFocus, onClick = onClick)
    ) {
        Artwork(poster, title, Modifier.fillMaxSize())
        if (poster.isNullOrBlank()) {
            Text(
                title, color = Color.White, fontSize = 17.sp, fontFamily = DisplayFont, fontWeight = FontWeight.Bold,
                lineHeight = 18.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(12.dp),
            )
        }
        if (badge != null) {
            Box(
                Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(6.dp))
                    .background(Color(0xB80A0610)).padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(badge, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}
