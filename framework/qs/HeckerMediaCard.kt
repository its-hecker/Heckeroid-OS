/* Copyright (C) 2026 Heckeroid OS; SPDX-License-Identifier: Apache-2.0 */
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.android.systemui.hecker

import android.media.session.PlaybackState
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.res.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

/** Terminal-styled media popup card used by the Motion Island media dialog. */
@Composable
fun HeckerMediaCard(modifier: Modifier = Modifier, square: Boolean = false, hideWhenInactive: Boolean = false,
    nativeFallback: (@Composable () -> Unit)? = null,
    sessionToken: android.media.session.MediaSession.Token? = null, musicOnly: Boolean = false,
    onInactive: (() -> Unit)? = null, compactRow: Boolean = false,
    squareWeight: () -> Float = { if (square) 1f else 0f },
    rowWeight: () -> Float = { if (compactRow) 1f else 0f },
    visible: () -> Boolean = { true }, dismissible: Boolean = false,
    onAppLaunched: (() -> Unit)? = null) {
    val context = LocalContext.current
    var snapshot by remember(context, sessionToken, musicOnly) {
        mutableStateOf<HeckerQsMedia.Snapshot?>(
            if (hideWhenInactive) HeckerQsMedia.peek(context, musicOnly, sessionToken) else null)
    }
    val media = remember(context, sessionToken, musicOnly) {
        HeckerQsMedia(context, { if (dismissible) HeckerMediaVisibility.observe(it); snapshot = it }, musicOnly, sessionToken)
    }
    DisposableEffect(media) { media.start(); onDispose { media.stop() } }
    val state = snapshot
    LaunchedEffect(state?.active) { if (state != null && !state.active) onInactive?.invoke() }
    if (hideWhenInactive && state?.active != true) {
        if (state != null) nativeFallback?.invoke()
        return
    }
    val ambient by HeckerAmbientCharging.state.collectAsState()
    val panelVisible by remember(visible) { derivedStateOf { visible() } }
    var position by remember { mutableStateOf(0L) }
    var seeking by remember { mutableStateOf(false) }
    LaunchedEffect(state, seeking, ambient.screenAwake, panelVisible) {
        if (seeking || !ambient.screenAwake || !panelVisible) return@LaunchedEffect
        do {
            position = state?.positionNow() ?: 0
            if (state?.playing != true) break
            delay(1000)
        } while (isActive)
    }
    val art = state?.artwork
    val cardColor = HeckerTerminalTheme.card()
    val borderColor = HeckerTerminalTheme.border()
    val fgColor = HeckerTerminalTheme.foreground()
    val secColor = HeckerTerminalTheme.secondary()
    val accentColor = HeckerTerminalTheme.accent()
    val shape = RoundedCornerShape(HeckerTerminalTheme.CardRadius)
    val fontScale = LocalConfiguration.current.fontScale.coerceIn(1f, 2f)
    val bounds = remember { Array(MediaCardGeometry.COUNT) { FloatArray(5) } }
    val preferredHeight = (if (compactRow) 76f + (fontScale - 1) * 32
        else if (square) 166f + (fontScale - 1) * 64 else 148f + (fontScale - 1) * 48).dp
    Box(modifier.fillMaxWidth().clip(shape)
        .clickable(enabled = state?.active == true && panelVisible, role = Role.Button,
            onClickLabel = context.getString(R.string.hecker_media_open_app)) {
            val target = media.launchTarget(state?.token)
            if (target != null && HeckerQsActions.media(target)) onAppLaunched?.invoke()
            else android.widget.Toast.makeText(context, R.string.hecker_media_open_failed,
                android.widget.Toast.LENGTH_SHORT).show()
        }
        .background(cardColor)
        .border(HeckerTerminalTheme.BorderWidth, borderColor, shape)) {
        Layout(modifier = Modifier.fillMaxWidth().heightIn(min = preferredHeight), content = {
            MediaArtwork(art)
            MediaTitles(state)
            val duration = state?.duration ?: 0L
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(mediaTime(position), color = secColor, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                Slider(value = position.toFloat().coerceIn(0f, duration.coerceAtLeast(1).toFloat()),
                    valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                    enabled = !square && !compactRow && duration > 0 && state?.supports(PlaybackState.ACTION_SEEK_TO) == true,
                    onValueChange = { seeking = true; position = it.toLong() },
                    onValueChangeFinished = { media.seek(position); seeking = false }, thumb = {},
                    track = { progress -> Box(Modifier.fillMaxWidth().height(3.dp).background(borderColor, CircleShape)) {
                        Box(Modifier.fillMaxWidth((progress.value / duration.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f))
                            .height(3.dp).background(accentColor, CircleShape))
                    } }, modifier = Modifier.weight(1f).height(28.dp)
                        .semantics { contentDescription = context.getString(R.string.hecker_media_seek) })
                Text(if (duration > 0) "−${mediaTime((duration - position).coerceAtLeast(0))}" else "",
                    color = secColor, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            }
            MediaButton(R.drawable.hecker_qs_previous, R.string.hecker_media_previous,
                !compactRow && state?.supports(PlaybackState.ACTION_SKIP_TO_PREVIOUS) == true) { media.previous() }
            MediaButton(if (state?.playing == true) R.drawable.hecker_qs_pause else R.drawable.hecker_qs_play,
                if (state?.playing == true) R.string.hecker_qs_pause else R.string.hecker_qs_play,
                accent = true) { media.playPause() }
            MediaButton(R.drawable.hecker_qs_next, R.string.hecker_media_next,
                !compactRow && state?.supports(PlaybackState.ACTION_SKIP_TO_NEXT) == true) { media.next() }
            MediaButton(R.drawable.hecker_qs_headphones, R.string.hecker_qs_media_output) { media.output() }
        }) { children, constraints ->
            val width = constraints.maxWidth
            val height = constraints.constrainHeight(preferredHeight.roundToPx())
            val tile = squareWeight(); val row = rowWeight()
            for (index in 0 until MediaCardGeometry.COUNT) {
                MediaCardGeometry.boundsInto(bounds[index], index, width / density, height / density, tile, row, fontScale)
            }
            val items = children.mapIndexed { index, child ->
                val b = bounds[index]
                child.measure(Constraints.fixed((b[2] * density).roundToInt().coerceAtLeast(1),
                    (b[3] * density).roundToInt().coerceAtLeast(1)))
            }
            layout(width, height) {
                items.forEachIndexed { index, item ->
                    val b = bounds[index]
                    if (b[4] > .001f) item.placeRelativeWithLayer((b[0] * density).roundToInt(),
                        (b[1] * density).roundToInt()) { alpha = b[4] }
                }
            }
        }
        if (dismissible) Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
            var menu by remember { mutableStateOf(false) }
            LaunchedEffect(panelVisible) { if (!panelVisible) menu = false }
            IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                Icon(painterResource(R.drawable.hecker_media_more),
                    contentDescription = context.getString(R.string.hecker_media_options),
                    tint = fgColor, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menu && panelVisible, onDismissRequest = { menu = false },
                modifier = Modifier.widthIn(min = 180.dp, max = 240.dp),
                shape = RoundedCornerShape(14.dp), containerColor = cardColor,
                tonalElevation = 0.dp) {
                DropdownMenuItem(text = { Text(context.getString(R.string.hecker_media_hide), color = fgColor, fontSize = 14.sp, fontFamily = FontFamily.Monospace) },
                    onClick = { menu = false; HeckerMediaVisibility.dismiss(state) })
                if (state?.active == true) DropdownMenuItem(
                    text = { Text(context.getString(R.string.hecker_media_stop_app), color = fgColor, fontSize = 14.sp, fontFamily = FontFamily.Monospace) }, onClick = {
                        menu = false
                        if (media.stopApp()) HeckerMediaVisibility.dismiss(state)
                        else android.widget.Toast.makeText(context, R.string.hecker_media_stop_failed,
                            android.widget.Toast.LENGTH_SHORT).show()
                    })
            }
        }
    }
}

@Composable
private fun MediaArtwork(art: android.graphics.Bitmap?) {
    val ambient by HeckerAmbientCharging.state.collectAsState()
    val motion = heckerFlowMotionAllowed() && ambient.screenAwake
    val arrival = remember { Animatable(1f) }
    LaunchedEffect(art, motion) {
        if (motion) { arrival.snapTo(.94f); arrival.animateTo(1f, spring(dampingRatio = .9f, stiffness = 430f)) }
        else arrival.snapTo(1f)
    }
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxSize().graphicsLayer { scaleX = arrival.value; scaleY = arrival.value }
        .clip(shape).background(HeckerTerminalTheme.iconBackground())
        .border(HeckerTerminalTheme.BorderWidth, HeckerTerminalTheme.border(), shape),
        contentAlignment = Alignment.Center) {
        Crossfade(art, animationSpec = if (motion) tween(320, easing = HeckerFlowEasing) else snap(), label = "mediaArtwork") { image ->
            if (image != null) Image(image.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(painterResource(R.drawable.hecker_qs_music), null, tint = HeckerTerminalTheme.accent(), modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun MediaTitles(state: HeckerQsMedia.Snapshot?, compact: Boolean = false) {
    val context = LocalContext.current
    val ambient by HeckerAmbientCharging.state.collectAsState()
    val motion = heckerFlowMotionAllowed() && ambient.screenAwake
    val caption = Pair(state?.title ?: context.getString(R.string.hecker_qs_play_last), state?.artist.orEmpty())
    Crossfade(caption, animationSpec = if (motion) tween(280, easing = HeckerFlowEasing) else snap(), label = "mediaTitles") { value ->
        Column {
            Text(value.first, color = HeckerTerminalTheme.foreground(), fontSize = if (compact) 12.sp else 14.sp,
                lineHeight = 18.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (value.second.isNotBlank()) {
                Text(value.second, color = HeckerTerminalTheme.secondary(), fontSize = if (compact) 10.sp else 12.sp,
                    lineHeight = 16.sp, fontFamily = FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun mediaTime(value: Long): String = "%d:%02d".format(value / 60000, value / 1000 % 60)

@Composable
private fun MediaButton(icon: Int, label: Int, enabled: Boolean = true, accent: Boolean = false, click: () -> Unit) {
    val context = LocalContext.current
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val ambient by HeckerAmbientCharging.state.collectAsState()
    val motion = heckerFlowMotionAllowed() && ambient.screenAwake
    val scale by animateFloatAsState(if (pressed && motion) .90f else 1f, spring(dampingRatio = .86f, stiffness = 650f), label = "mediaPress")
    val shape = RoundedCornerShape(12.dp)
    val bg = if (accent) HeckerTerminalTheme.accent() else Color.Transparent
    val tint = if (accent) HeckerTerminalTheme.onAccent()
        else HeckerTerminalTheme.foreground().copy(alpha = if (enabled) 1f else .3f)
    Box(Modifier.size(44.dp).graphicsLayer { scaleX = scale; scaleY = scale }
        .clip(shape).background(bg)
        .semantics { contentDescription = context.getString(label); role = Role.Button }
        .clickable(enabled = enabled, interactionSource = interactions,
            indication = androidx.compose.foundation.LocalIndication.current, onClick = click),
        contentAlignment = Alignment.Center) {
        Crossfade(icon, animationSpec = if (motion) tween(180, easing = HeckerFlowEasing) else snap(), label = "mediaTransport") { value ->
            Icon(painterResource(value), null, tint = tint, modifier = Modifier.size(22.dp))
        }
    }
}
