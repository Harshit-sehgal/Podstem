package me.kavishdevar.librepods.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.annotation.RawRes
import java.nio.ByteOrder

/** Decodes one of the app's own recordings, all 48 kHz stereo, into memory. */
fun decodeRecording(context: Context, @RawRes recording: Int): ShortArray {
    val extractor = MediaExtractor()
    context.resources.openRawResourceFd(recording).use { extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
    val format = extractor.getTrackFormat(0)
    extractor.selectTrack(0)
    // a little room on top: the length in the file is rounded
    val out = ShortArray((format.getLong(MediaFormat.KEY_DURATION) * 48 / 1000 * 2).toInt() + 48_000)
    var size = 0
    val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
    try {
        codec.configure(format, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var fed = false
        while (true) {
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
            val count = minOf(info.size / 2, out.size - size)
            pcm.position(info.offset / 2)
            pcm.get(out, size, count)
            size += count
            codec.releaseOutputBuffer(output, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
    } finally {
        codec.release()
        extractor.release()
    }
    return out.copyOf(size / 2 * 2)
}
