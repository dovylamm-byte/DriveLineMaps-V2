package com.dovy.carlauncher.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.dovy.carlauncher.data.Prefs
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Spoken turn instructions, warnings and the greeting. Music is turned down while it talks. */
class Voice(ctx: Context, private val prefs: Prefs) {
    private var ready = false
    private lateinit var tts: TextToSpeech
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val pending = AtomicInteger(0)
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs)
        .setOnAudioFocusChangeListener { }
        .build()

    init {
        tts = TextToSpeech(ctx.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts.language = Locale.US
                tts.setAudioAttributes(attrs)
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) = finished()
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) = finished()
                })
            }
        }
    }

    private fun finished() {
        if (pending.decrementAndGet() <= 0) {
            pending.set(0)
            audio.abandonAudioFocusRequest(focus)
        }
    }

    fun say(text: String, force: Boolean = false) {
        if (!ready || (!prefs.voice && !force)) return
        if (prefs.duckForVoice) {
            pending.incrementAndGet()
            audio.requestAudioFocus(focus)
        }
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, "u" + System.nanoTime())
    }
}
