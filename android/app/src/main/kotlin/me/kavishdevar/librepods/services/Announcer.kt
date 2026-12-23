package me.kavishdevar.librepods.services

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log

private const val TAG = "Announcer"

/** Reads text into the wearer's ears, lowering whatever plays meanwhile. */
class Announcer(private val context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()

    private var speech: TextToSpeech? = null
    private var ready = false
    private var waiting: String? = null
    private var pending = 0
    private var nextId = 0

    @Synchronized
    fun say(text: String) {
        val engine = speech
        if (engine == null) {
            waiting = text
            speech = TextToSpeech(context) { status -> onReady(status) }
        } else if (ready) {
            speak(engine, text)
        } else {
            waiting = text
        }
    }

    @Synchronized
    private fun onReady(status: Int) {
        val engine = speech ?: return
        if (status != TextToSpeech.SUCCESS) {
            Log.w(TAG, "no text to speech engine: $status")
            shutdown()
            return
        }
        engine.setAudioAttributes(attributes)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = finished()
            override fun onStop(id: String?, interrupted: Boolean) = finished()
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) = finished()
        })
        ready = true
        waiting?.let { speak(engine, it) }
        waiting = null
    }

    private fun speak(engine: TextToSpeech, text: String) {
        if (audioManager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        pending++
        if (engine.speak(text, TextToSpeech.QUEUE_ADD, Bundle(), "announcement-${nextId++}") != TextToSpeech.SUCCESS) finished()
    }

    @Synchronized
    private fun finished() {
        pending = (pending - 1).coerceAtLeast(0)
        if (pending == 0) audioManager.abandonAudioFocusRequest(focus)
    }

    @Synchronized
    fun stop() {
        waiting = null
        speech?.stop()
        pending = 0
        audioManager.abandonAudioFocusRequest(focus)
    }

    @Synchronized
    fun shutdown() {
        speech?.shutdown()
        speech = null
        ready = false
        pending = 0
        audioManager.abandonAudioFocusRequest(focus)
    }
}
