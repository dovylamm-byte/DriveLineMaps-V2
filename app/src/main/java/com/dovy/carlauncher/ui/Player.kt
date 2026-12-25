package com.dovy.carlauncher.ui

import android.content.Intent
import android.graphics.Bitmap
import android.provider.Settings as SysSettings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.media.NowPlaying
import kotlinx.coroutines.delay

/** Opens the full-screen player (provided by MainActivity); null where there's no room for it. */
val LocalOpenPlayer = staticCompositionLocalOf<(() -> Unit)?> { null }

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Album art blown up from a tiny copy: a soft, blurred backdrop that also works on Android 10. */
@Composable
private fun rememberBackdrop(art: Bitmap?): ImageBitmap? = remember(art) {
    art?.let { try { Bitmap.createScaledBitmap(it, 12, 12, true).asImageBitmap() } catch (e: Exception) { null } }
}

@Composable
private fun ArtBackdrop(np: NowPlaying?, strength: Float) {
    val back = rememberBackdrop(np?.art)
    val tint = np?.tint?.let { Color(it) } ?: Ac.Blue
    Box(Modifier.fillMaxSize()) {
        if (back != null) Image(back, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.55f * strength)
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(tint.copy(alpha = 0.35f * strength), Color.Transparent))))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Ac.Black.copy(alpha = 0.55f), Ac.Black.copy(alpha = 0.85f)))))
    }
}

@Composable
internal fun ArtImage(np: NowPlaying?, size: Dp, corner: Dp, onClick: (() -> Unit)?) {
    val art = np?.art
    Box(
        Modifier.size(size).clip(RoundedCornerShape(corner))
            .background(Brush.linearGradient(listOf(Ac.Blue, Ac.BlueDeep, Ac.Silver)))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(corner))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) Image(art.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.MusicNote, null, tint = Color.White, modifier = Modifier.size(size * 0.45f))
    }
}

/** Live position + a seek bar you can tap or drag (only when the app allows seeking). */
@Composable
private fun SeekBar(app: CarApp, np: NowPlaying, height: Dp, showTimes: Boolean, timeSize: Int = 11) {
    var pos by remember { mutableLongStateOf(np.positionNow()) }
    var dragFrac by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(np) { while (true) { pos = np.positionNow(); delay(500) } }
    val dur = np.durationMs
    val frac = dragFrac ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val tint = np.tint?.let { Color(it) } ?: Ac.Blue
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(height + 14.dp)
                .then(if (np.canSeek) Modifier
                    .pointerInput(np.title) { detectTapGestures { o -> app.media.seekTo((o.x / size.width * dur).toLong()) } }
                    .pointerInput(np.title) {
                        detectHorizontalDragGestures(
                            onDragEnd = { dragFrac?.let { app.media.seekTo((it * dur).toLong()) }; dragFrac = null },
                            onDragCancel = { dragFrac = null },
                        ) { ch, _ -> dragFrac = (ch.position.x / size.width).coerceIn(0f, 1f) }
                    } else Modifier),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f)))
            Box(Modifier.fillMaxWidth(frac).height(height).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Ac.Blue, tint))))
        }
        if (showTimes && dur > 0) Row(Modifier.fillMaxWidth()) {
            Text(fmt(if (dragFrac != null) (frac * dur).toLong() else pos), fontSize = timeSize.sp, color = Ac.SilverDim, modifier = Modifier.weight(1f))
            Text("-" + fmt(dur - (if (dragFrac != null) (frac * dur).toLong() else pos)), fontSize = timeSize.sp, color = Ac.SilverDim)
        }
    }
}

@Composable
internal fun CtlBtn(icon: ImageVector, size: Dp, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = when { !enabled -> Ac.Muted; active -> Ac.Blue; else -> Ac.Silver }, modifier = Modifier.size(size * 0.62f))
        if (active) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp).size(4.dp).clip(CircleShape).background(Ac.Blue))
    }
}

@Composable
internal fun PlayBtn(app: CarApp, np: NowPlaying?, size: Dp) {
    val tint = np?.tint?.let { Color(it) } ?: Ac.Blue
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(Ac.Blue, tint))).clickable { app.media.playPause() },
        contentAlignment = Alignment.Center,
    ) { Icon(if (np?.playing == true) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/pause", tint = Color.White, modifier = Modifier.size(size * 0.6f)) }
}

/** One of the playing app's own buttons (like / thumbs / add…), drawn with its own icon. */
@Composable
private fun AppActionBtn(app: CarApp, a: com.dovy.carlauncher.media.PlayerAction, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).clickable { app.media.customAction(a) }, contentAlignment = Alignment.Center) {
        val ic = remember(a.icon) { a.icon?.asImageBitmap() }
        if (ic != null) Image(ic, a.name, Modifier.size(size * 0.55f), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Ac.Silver))
        else Text(a.name.take(2), color = Ac.Silver, fontSize = 12.sp)
    }
}

// ------------------------------------------------------------------ home tile
@Composable
internal fun NowPlayingPanel(app: CarApp, modifier: Modifier, openMusic: () -> Unit, launchApp: (String) -> Unit = {}) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val np by app.media.now.collectAsState()
    val ctx = LocalContext.current
    val access = remember(np) { app.media.hasAccess }
    val openPlayer = LocalOpenPlayer.current
    Panel(modifier, padding = 0.dp) {
        ArtBackdrop(np, 1f)
        Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ArtImage(np, 78.dp, 12.dp) { if (openPlayer != null) openPlayer() else openMusic() }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val cur = np
                    Column(Modifier.weight(1f).clickable { if (openPlayer != null) openPlayer() else openMusic() }) {
                        when {
                            cur != null && cur.title.isNotBlank() -> {
                                Text(cur.title, fontSize = 16.sp, color = Ac.Text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOf(cur.artist, cur.album).filter { it.isNotBlank() }.joinToString(" · "),
                                    fontSize = 13.sp, color = Ac.SilverDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            !access -> Text("Tap to show song info", fontSize = 13.sp, color = Ac.Blue,
                                modifier = Modifier.clickable {
                                    ctx.startActivity(Intent(SysSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                })
                            else -> Text("Nothing playing", fontSize = 14.sp, color = Ac.SilverDim)
                        }
                    }
                    // quick switch between music apps (Settings → Music & voice)
                    for (pkg in app.prefs.musicSources) {
                        val icon = rememberAppInfo(pkg)?.second
                        Box(
                            Modifier.padding(start = 6.dp).size(28.dp).clip(RoundedCornerShape(8.dp))
                                .border(if (np?.pkg == pkg) 2.dp else 0.dp, if (np?.pkg == pkg) Ac.Blue else Color.Transparent, RoundedCornerShape(8.dp))
                                .clickable { launchApp(pkg) },
                            contentAlignment = Alignment.Center,
                        ) { if (icon != null) Image(icon, null, Modifier.size(22.dp)) }
                    }
                }
                np?.takeIf { it.durationMs > 0 }?.let { SeekBar(app, it, 3.dp, showTimes = false) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    val cur = np
                    if (cur?.shuffle != null) CtlBtn(Icons.Filled.Shuffle, 34.dp, active = cur.shuffle) { app.media.toggleShuffle() }
                    CtlBtn(Icons.Filled.SkipPrevious, 36.dp) { app.media.previous() }
                    PlayBtn(app, cur, 40.dp)
                    CtlBtn(Icons.Filled.SkipNext, 36.dp) { app.media.next() }
                    if (cur?.repeat != null) CtlBtn(if (cur.repeat == 1) Icons.Filled.RepeatOne else Icons.Filled.Repeat, 34.dp, active = cur.repeat != 0) { app.media.cycleRepeat() }
                    cur?.actions?.firstOrNull()?.let { AppActionBtn(app, it, 34.dp) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ full-screen player
@Composable
fun NowPlayingScreen(app: CarApp, onClose: () -> Unit, openApp: (String) -> Unit) {
    val np by app.media.now.collectAsState()
    val cur = np
    Box(Modifier.fillMaxSize().background(Ac.Black).clickable(enabled = false) {}) {
        ArtBackdrop(cur, 1.4f)
        Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            // art
            ArtImage(cur, 300.dp, 22.dp, null)
            // details + controls
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val info = cur?.pkg?.let { rememberAppInfo(it) }
                    info?.second?.let { Image(it, null, Modifier.size(26.dp)) }
                    Spacer(Modifier.width(8.dp))
                    Text(info?.first?.let { "Playing on $it" } ?: "Now playing", color = Ac.SilverDim, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    if (cur != null) PillButton("Open app", primary = false, icon = Icons.Filled.OpenInNew) { openApp(cur.pkg) }
                }
                Text(cur?.title?.ifBlank { null } ?: "Nothing playing", color = Ac.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 34.sp)
                if (cur == null) {
                    val ctx = LocalContext.current
                    if (!app.media.hasAccess) {
                        Text("Driveline needs notification access to see what's playing.", color = Ac.SilverDim, fontSize = 15.sp)
                        PillButton("Allow access") {
                            ctx.startActivity(Intent(SysSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    } else {
                        Text("Start music in Spotify, YouTube Music, the radio… The buttons below still work: they send play / skip to whatever app has the audio.",
                            color = Ac.SilverDim, fontSize = 15.sp)
                    }
                }
                if (cur != null) {
                    Text(cur.artist, color = Ac.Silver, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (cur.album.isNotBlank()) Text(cur.album, color = Ac.SilverDim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    if (cur.durationMs > 0) SeekBar(app, cur, 5.dp, showTimes = true, timeSize = 13)
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    CtlBtn(Icons.Filled.Shuffle, 54.dp, active = cur?.shuffle == true, enabled = cur?.shuffle != null) { app.media.toggleShuffle() }
                    CtlBtn(Icons.Filled.SkipPrevious, 60.dp) { app.media.previous() }
                    PlayBtn(app, cur, 78.dp)
                    CtlBtn(Icons.Filled.SkipNext, 60.dp) { app.media.next() }
                    CtlBtn(if (cur?.repeat == 1) Icons.Filled.RepeatOne else Icons.Filled.Repeat, 54.dp,
                        active = (cur?.repeat ?: 0) != 0, enabled = cur?.repeat != null) { app.media.cycleRepeat() }
                }
                // the playing app's own buttons, with their names
                if (cur != null && cur.actions.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        for (a in cur.actions.take(5)) {
                            Row(
                                Modifier.padding(horizontal = 5.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Ac.Line, RoundedCornerShape(50)).clickable { app.media.customAction(a) }
                                    .padding(start = 6.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppActionBtn(app, a, 30.dp)
                                Text(a.name, color = Ac.Silver, fontSize = 13.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
            // up next
            if (cur != null && cur.queue.isNotEmpty()) {
                Column(Modifier.width(250.dp).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(Ac.Black.copy(alpha = 0.55f))
                    .border(1.dp, Ac.Line, RoundedCornerShape(18.dp)).padding(12.dp)) {
                    Label("Up next", Modifier.padding(bottom = 6.dp))
                    LazyColumn(Modifier.weight(1f)) {
                        items(cur.queue, key = { it.id }) { q ->
                            val playing = q.id == cur.activeQueueId
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(if (playing) Ac.Blue.copy(alpha = 0.16f) else Color.Transparent)
                                    .clickable { app.media.playQueueItem(q.id) }.padding(horizontal = 8.dp, vertical = 7.dp),
                            ) {
                                Text(q.title, color = if (playing) Ac.Blue else Ac.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (q.subtitle.isNotBlank()) Text(q.subtitle, color = Ac.SilverDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        Box(
            Modifier.align(Alignment.TopStart).padding(14.dp).size(48.dp).clip(CircleShape).background(Ac.PanelHi)
                .border(1.dp, Ac.Line, CircleShape).clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Close, "Close", tint = Ac.Text) }
    }
}
