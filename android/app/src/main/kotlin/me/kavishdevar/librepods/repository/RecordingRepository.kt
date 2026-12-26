package me.kavishdevar.librepods.repository

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.audio.WavWriter
import me.kavishdevar.librepods.core.data.recording.Recording
import java.io.File
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

class RecordingRepository(
    context: Context
) {
    private val recordingsDir = context.getExternalFilesDir(Environment.DIRECTORY_RECORDINGS)?: File(
        context.getExternalFilesDir(null),
        "Recordings"
    )

    fun createRecording(): Recording {
        val now = Clock.System.now()

        val uuid = Uuid.random()

        val file = File(
            recordingsDir,
            "${uuid}_${now.toEpochMilliseconds()}.wav"
        )

        return Recording(
            uuid = uuid,
            file = file,
            createdAt = now
        )
    }

    suspend fun recordings(): List<Recording> = withContext(Dispatchers.IO) { readRecordings(recordingsDir) }
}

/** Newest first. Opens each file for its length; one that can't be read counts as empty. */
fun readRecordings(folder: File): List<Recording> =
    folder
        .listFiles { f -> f.extension == "wav" }
        ?.map {
            Recording(
                uuid = Uuid.parse(it.name.split("_")[0]),
                file = it,
                createdAt = Instant.fromEpochMilliseconds(it.lastModified()),
                seconds = runCatching { WavWriter.seconds(it) }.getOrDefault(0)
            )
        }
        ?.sortedByDescending { it.createdAt }
        ?: emptyList()
