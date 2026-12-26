package me.kavishdevar.librepods.repository

import me.kavishdevar.librepods.audio.WavWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.uuid.Uuid

class RecordingRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun file(hour: Int) = File(folder.root, "${Uuid.random()}_$hour.wav")
    private fun File.madeAt(hour: Int) = apply { setLastModified(1_750_000_000_000 + hour * 3_600_000L) }

    @Test
    fun `the newest comes first, each with its length`() {
        val hours = listOf(3, 0, 4, 1, 2)
        hours.forEach { hour ->
            file(hour).apply { WavWriter(this).use { wav -> repeat(hour) { wav.write(ShortArray(64_000)) } } }.madeAt(hour)
        }
        val recordings = readRecordings(folder.root)
        assertEquals(listOf(4L, 3L, 2L, 1L, 0L), recordings.map { it.seconds })
        assertEquals(recordings.map { it.file.lastModified() }, recordings.map { it.createdAt.toEpochMilliseconds() })
    }

    @Test
    fun `a cut off file is still listed, other files are not`() {
        file(1).writeBytes(ByteArray(10)) // the app was killed while it wrote the start
        File(folder.root, "notes.txt").writeText("not a recording")
        assertEquals(listOf(0L), readRecordings(folder.root).map { it.seconds })
    }

    @Test
    fun `no folder yet is no recordings`() {
        assertTrue(readRecordings(File(folder.root, "missing")).isEmpty())
    }
}
