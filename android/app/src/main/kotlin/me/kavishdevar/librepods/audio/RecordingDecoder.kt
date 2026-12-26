package me.kavishdevar.librepods.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.annotation.RawRes
import java.nio.ByteOrder
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/** Interleaved stereo that can be played while the rest of it is still being decoded. */
class GrowingRecording(capacity: Int) {
    val pcm = ShortArray(capacity)

    /** How many samples are there. */
    @Volatile
    var size = 0
        private set

    /** Whether [size] is final. */
    @Volatile
    var complete = false
        private set
    private var failure: Throwable? = null
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()

    /** Says that [pcm] now holds [size] samples. */
    fun grow(size: Int) = lock.withLock {
        this.size = size
        changed.signalAll()
    }

    /** No more is coming, because it ended or because of [failure]. */
    fun end(failure: Throwable? = null) = lock.withLock {
        this.failure = failure
        complete = true
        changed.signalAll()
    }

    /** Waits until there are [samples] or all there will be. Throws if decoding failed. */
    fun await(samples: Int) = lock.withLock {
        while (size < samples && !complete) changed.await()
        failure?.let { throw IllegalStateException("couldn't decode the recording", it) }
    }
}

/** Decodes one of the app's own recordings, all 48 kHz stereo, into memory while [wanted]. Returns at once. */
fun decodeRecording(context: Context, @RawRes recording: Int, wanted: () -> Boolean): GrowingRecording {
    val extractor = MediaExtractor()
    try {
        context.resources.openRawResourceFd(recording).use { extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        val format = extractor.getTrackFormat(0)
        extractor.selectTrack(0)
        // a little room on top: the length in the file is rounded
        val out = GrowingRecording((format.getLong(MediaFormat.KEY_DURATION) * 48 / 1000 * 2).toInt() + 48_000)
        thread(name = "decode") {
            try {
                decode(extractor, format, out, wanted)
                out.end()
            } catch (failure: Throwable) {
                // Always wake the audio thread, even if codec setup or decoding fails with an Error.
                out.end(failure)
                if (failure is Error) throw failure
            } finally {
                extractor.release()
            }
        }
        return out
    } catch (e: Exception) {
        extractor.release()
        throw e
    }
}

private fun decode(extractor: MediaExtractor, format: MediaFormat, out: GrowingRecording, wanted: () -> Boolean) {
    var size = 0
    val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
    try {
        codec.configure(format, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var fed = false
        while (wanted()) {
            if (!fed) {
                val input = codec.dequeueInputBuffer(10_000)
                if (input >= 0) {
                    val read = extractor.readSampleData(codec.getInputBuffer(input)!!, 0)
                    fed = read < 0
                    codec.queueInputBuffer(input, 0, maxOf(read, 0), extractor.sampleTime.coerceAtLeast(0), if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    extractor.advance()
                }
            }
            val output = codec.dequeueOutputBuffer(info, 10_000)
            if (output < 0) continue
            val pcm = codec.getOutputBuffer(output)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
            val count = minOf(info.size / 2, out.pcm.size - size)
            pcm.position(info.offset / 2)
            pcm.get(out.pcm, size, count)
            size += count
            out.grow(size)
            codec.releaseOutputBuffer(output, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
    } finally {
        codec.release()
    }
}
