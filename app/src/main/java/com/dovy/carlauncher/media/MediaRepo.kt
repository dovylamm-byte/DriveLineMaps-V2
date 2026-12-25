package com.dovy.carlauncher.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat
import com.dovy.carlauncher.CarApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Exists only so the user can grant "notification access", which unlocks reading media sessions. */
class MediaListener : NotificationListenerService()

/** A button the playing app itself offers (e.g. Spotify's ♥ Like), shown with the app's own icon. */
data class PlayerAction(val id: String, val name: String, val icon: Bitmap?)

data class QueueItem(val id: Long, val title: String, val subtitle: String)

data class NowPlaying(
    val title: String,
    val artist: String,
    val art: Bitmap?,
    val playing: Boolean,
    val pkg: String,
    val album: String = "",
    val durationMs: Long = 0,
    /** Position at [positionAt] (elapsedRealtime); advance by [speed] while playing. */
    val positionMs: Long = 0,
    val positionAt: Long = 0,
    val speed: Float = 1f,
    val canSeek: Boolean = false,
    /** null when the app doesn't support it */
    val shuffle: Boolean? = null,
    /** 0 off, 1 one, 2 all; null when unsupported */
    val repeat: Int? = null,
    val actions: List<PlayerAction> = emptyList(),
    val queue: List<QueueItem> = emptyList(),
    val activeQueueId: Long = -1,
    /** A colour picked from the album art, for the tile's glow. */
    val tint: Int? = null,
) {
    fun positionNow(): Long {
        if (!playing || positionAt == 0L) return positionMs
        val p = positionMs + ((SystemClock.elapsedRealtime() - positionAt) * speed).toLong()
        return if (durationMs > 0) p.coerceIn(0, durationMs) else p
    }
}

/**
 * Reads whatever is playing (CarPlay/phone-link app, built-in player, Spotify...) through Android's
 * media sessions, including album art, progress, shuffle/repeat and the app's own extra buttons.
 * If an app doesn't publish a session, the buttons still work by sending standard media keys,
 * which most link apps pass on to the phone.
 */
class MediaRepo(private val app: CarApp) {
    private val _now = MutableStateFlow<NowPlaying?>(null)
    val now: StateFlow<NowPlaying?> = _now
    private var controller: MediaController? = null
    private var compat: MediaControllerCompat? = null
    private var started = false

    val hasAccess: Boolean
        get() = NotificationManagerCompat.getEnabledListenerPackages(app).contains(app.packageName)

    private val component get() = ComponentName(app, MediaListener::class.java)

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
        override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onQueueChanged(queue: MutableList<android.media.session.MediaSession.QueueItem>?) = refresh()
        override fun onSessionDestroyed() { controller = null; compat = null; _now.value = null }
    }
    private val compatCallback = object : MediaControllerCompat.Callback() {
        override fun onShuffleModeChanged(shuffleMode: Int) = refresh()
        override fun onRepeatModeChanged(repeatMode: Int) = refresh()
    }

    /** Safe to call repeatedly (e.g. every time the launcher comes back to the front). */
    fun start() {
        if (started || !hasAccess) return
        try {
            val msm = app.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            msm.addOnActiveSessionsChangedListener(sessionsListener, component)
            pick(msm.getActiveSessions(component))
            started = true
        } catch (e: SecurityException) {
            // access not granted yet
        }
    }

    private fun pick(list: List<MediaController>?) {
        val best = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken) { refresh(); return }
        controller?.unregisterCallback(callback)
        try { compat?.unregisterCallback(compatCallback) } catch (e: Exception) { }
        controller = best
        compat = best?.let {
            try { MediaControllerCompat(app, MediaSessionCompat.Token.fromToken(it.sessionToken)) } catch (e: Exception) { null }
        }
        best?.registerCallback(callback)
        try { compat?.registerCallback(compatCallback) } catch (e: Exception) { }
        refresh()
    }

    private val iconCache = HashMap<String, Bitmap?>()
    private var tintFor: Pair<Bitmap, Int?>? = null

    private fun appIcon(pkg: String, res: Int): Bitmap? = iconCache.getOrPut("$pkg:$res") {
        try {
            val d = app.createPackageContext(pkg, 0).resources.getDrawable(res, null)
            val w = d.intrinsicWidth.takeIf { it > 0 } ?: 48; val h = d.intrinsicHeight.takeIf { it > 0 } ?: 48
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> d.setBounds(0, 0, w, h); d.draw(Canvas(b)) }
        } catch (e: Exception) { null }
    }

    /** Average of the art's more colourful pixels: a cheap "dominant colour". */
    private fun tintOf(art: Bitmap?): Int? {
        if (art == null) return null
        tintFor?.let { if (it.first === art) return it.second }
        val t = try {
            val s = Bitmap.createScaledBitmap(art, 16, 16, true)
            var r = 0L; var g = 0L; var b = 0L; var n = 0L
            for (y in 0 until 16) for (x in 0 until 16) {
                val c = s.getPixel(x, y)
                val cr = (c shr 16) and 255; val cg = (c shr 8) and 255; val cb = c and 255
                val mx = maxOf(cr, cg, cb); val mn = minOf(cr, cg, cb)
                val w = (mx - mn) + 8                       // favour saturated pixels
                r += cr * w; g += cg * w; b += cb * w; n += w
            }
            if (n == 0L) null else (0xFF shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
        } catch (e: Exception) { null }
        tintFor = art to t
        return t
    }

    private fun refresh() {
        val c = controller ?: run { _now.value = null; return }
        val md = c.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        val album = md?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val st = c.playbackState
        val playing = st?.state == PlaybackState.STATE_PLAYING
        val duration = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val canSeek = st != null && (st.actions and PlaybackState.ACTION_SEEK_TO) != 0L && duration > 0
        val cp = compat
        val shuffle = try {
            val m = cp?.shuffleMode ?: PlaybackStateCompat.SHUFFLE_MODE_INVALID
            if (m == PlaybackStateCompat.SHUFFLE_MODE_INVALID) null else m != PlaybackStateCompat.SHUFFLE_MODE_NONE
        } catch (e: Exception) { null }
        val repeat = try {
            when (cp?.repeatMode ?: PlaybackStateCompat.REPEAT_MODE_INVALID) {
                PlaybackStateCompat.REPEAT_MODE_NONE -> 0
                PlaybackStateCompat.REPEAT_MODE_ONE -> 1
                PlaybackStateCompat.REPEAT_MODE_ALL, PlaybackStateCompat.REPEAT_MODE_GROUP -> 2
                else -> null
            }
        } catch (e: Exception) { null }
        val actions = st?.customActions.orEmpty().map { a ->
            PlayerAction(a.action, a.name?.toString() ?: "", appIcon(c.packageName, a.icon))
        }
        val queue = c.queue.orEmpty().take(50).map { q ->
            QueueItem(q.queueId, q.description.title?.toString() ?: "", q.description.subtitle?.toString() ?: "")
        }
        _now.value = NowPlaying(
            title, artist, art, playing, c.packageName,
            album = album, durationMs = duration, positionMs = st?.position ?: 0, positionAt = st?.lastPositionUpdateTime ?: 0,
            speed = st?.playbackSpeed?.takeIf { it > 0 } ?: 1f, canSeek = canSeek, shuffle = shuffle, repeat = repeat,
            actions = actions, queue = queue, activeQueueId = st?.activeQueueItemId ?: -1, tint = tintOf(art),
        )
    }

    fun playPause() {
        val c = controller
        if (c != null) {
            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
        } else key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    }

    /** Startup "resume": play whatever was playing last (most players respond to the play key). */
    fun resume() {
        val c = controller
        if (c != null) c.transportControls.play() else key(KeyEvent.KEYCODE_MEDIA_PLAY)
    }

    fun next() { controller?.transportControls?.skipToNext() ?: key(KeyEvent.KEYCODE_MEDIA_NEXT) }
    fun previous() { controller?.transportControls?.skipToPrevious() ?: key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
    fun seekTo(ms: Long) { controller?.transportControls?.seekTo(ms) }
    fun playQueueItem(id: Long) { controller?.transportControls?.skipToQueueItem(id) }
    fun customAction(a: PlayerAction) { controller?.transportControls?.sendCustomAction(a.id, null) }

    fun toggleShuffle() {
        val cp = compat ?: return
        val on = _now.value?.shuffle == true
        cp.transportControls.setShuffleMode(if (on) PlaybackStateCompat.SHUFFLE_MODE_NONE else PlaybackStateCompat.SHUFFLE_MODE_ALL)
    }

    /** off → all → one → off */
    fun cycleRepeat() {
        val cp = compat ?: return
        cp.transportControls.setRepeatMode(when (_now.value?.repeat) {
            0 -> PlaybackStateCompat.REPEAT_MODE_ALL
            2 -> PlaybackStateCompat.REPEAT_MODE_ONE
            else -> PlaybackStateCompat.REPEAT_MODE_NONE
        })
    }

    private fun key(code: Int) {
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }
}
