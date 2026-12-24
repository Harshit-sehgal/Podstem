package me.kavishdevar.librepods.audio

import android.content.Context
import java.io.File

/** Writes the AirPods' 64 kHz microphone to a file, only the voice if [isolate]. */
class RecordingWriter(context: Context, file: File, isolate: Boolean) : AutoCloseable {
    private val writer = WavWriter(file, sampleRate = if (isolate) 48_000 else 64_000)
    private val resampler = Resampler64To48()
    private val isolation = if (isolate) VoiceIsolation(context) else null
    private var closed = false

    // frames arrive on another thread than the one that stops the recording
    @Synchronized
    fun write(pcm: ByteArray) {
        if (closed) return
        if (isolation == null) return writer.write(pcm)
        val samples = ShortArray(pcm.size / 2) { ((pcm[it * 2].toInt() and 0xFF) or (pcm[it * 2 + 1].toInt() shl 8)).toShort() }
        writer.write(isolation.process(resampler.process(samples)))
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        isolation?.close()
        writer.close()
    }
}
