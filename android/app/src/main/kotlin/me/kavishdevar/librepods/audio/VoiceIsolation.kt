package me.kavishdevar.librepods.audio

import android.content.Context
import android.content.Context.MODE_PRIVATE
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.R

private const val FRAME = 480 // 10 ms at 48 kHz

/** Removes everything but voices from 48 kHz mono, with RNNoise. Not for use from two threads. */
class VoiceIsolation(context: Context) : AutoCloseable {
    companion object {
        init {
            System.loadLibrary("voice_isolation")
        }
    }

    private var state = create(context.resources.openRawResource(R.raw.voice_isolation_model).use { it.readBytes() })
        .also { check(it != 0L) { "the voice isolation model doesn't load" } }
    private var pending = ShortArray(0)

    /** Cleans whole frames in place, for a caller that reads 10 ms at a time. */
    fun processFrame(samples: ShortArray) {
        require(samples.size == FRAME)
        process(state, samples, 0)
    }

    /** Takes any amount and returns what is ready; the rest comes with the next call. */
    fun process(samples: ShortArray): ShortArray {
        val all = pending + samples
        val ready = all.size / FRAME * FRAME
        for (offset in 0 until ready step FRAME) process(state, all, offset)
        pending = all.copyOfRange(ready, all.size)
        return all.copyOf(ready)
    }

    override fun close() {
        if (state != 0L) destroy(state)
        state = 0
    }

    private external fun create(model: ByteArray): Long
    private external fun process(state: Long, samples: ShortArray, offset: Int)
    private external fun destroy(state: Long)
}

/** Whether the recorder and Live Listen isolate voices; the two are used for different things. */
object VoiceIsolationSettings {
    private val _recorder = MutableStateFlow(false)
    val recorder: StateFlow<Boolean> = _recorder.asStateFlow()
    private val _liveListen = MutableStateFlow(false)
    val liveListen: StateFlow<Boolean> = _liveListen.asStateFlow()

    private fun saved(context: Context) = context.getSharedPreferences("voice_isolation", MODE_PRIVATE)

    fun load(context: Context) {
        _recorder.value = saved(context).getBoolean("recorder", false)
        _liveListen.value = saved(context).getBoolean("live_listen", false)
    }

    fun setRecorder(context: Context, on: Boolean) {
        _recorder.value = on
        saved(context).edit { putBoolean("recorder", on) }
    }

    fun setLiveListen(context: Context, on: Boolean) {
        _liveListen.value = on
        saved(context).edit { putBoolean("live_listen", on) }
    }
}
