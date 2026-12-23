package me.kavishdevar.librepods.services

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/** A rising chirp, looped on one or both AirPods until stopped, at whatever the media volume is. */
class FindSound {
    private var track: AudioTrack? = null

    fun play(output: AudioDeviceInfo, left: Boolean, right: Boolean) {
        stop()
        val samples = findChirp(left, right)
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(FIND_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
            .apply {
                write(samples, 0, samples.size)
                setLoopPoints(0, samples.size / 2, -1)
                preferredDevice = output
                play()
            }
    }

    fun stop() {
        track?.release()
        track = null
    }
}

const val FIND_SAMPLE_RATE = 44_100

/** One second, interleaved stereo: three chirps of 150 ms climbing from 2 to 4 kHz, then silence. */
fun findChirp(left: Boolean, right: Boolean): ShortArray {
    val out = ShortArray(FIND_SAMPLE_RATE * 2)
    val chirp = FIND_SAMPLE_RATE * 150 / 1000
    val gap = FIND_SAMPLE_RATE * 50 / 1000
    repeat(3) { n ->
        var phase = 0.0
        for (i in 0 until chirp) {
            val progress = i.toDouble() / chirp
            phase += 2 * PI * (2000 + 2000 * progress) / FIND_SAMPLE_RATE
            val fade = sin(PI * progress) // starts and ends silent, so it doesn't click
            val value = (sin(phase) * fade * Short.MAX_VALUE * 0.9).toInt().toShort()
            val frame = n * (chirp + gap) + i
            if (left) out[frame * 2] = value
            if (right) out[frame * 2 + 1] = value
        }
    }
    return out
}
