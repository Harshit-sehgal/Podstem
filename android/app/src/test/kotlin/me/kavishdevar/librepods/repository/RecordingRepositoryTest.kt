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
    fun `malformed wav names and wav directories are skipped`() {
        file(1).writeBytes(ByteArray(10))
        File(folder.root, "not-a-uuid.wav").writeBytes(ByteArray(44))
        File(folder.root, "also_bad_uuid.wav").writeBytes(ByteArray(44))
        File(folder.root, "directory.wav").mkdir()

        assertEquals(listOf(0L), readRecordings(folder.root).map { it.seconds })
    }

    @Test
    fun `different filenames with the same uuid stay distinct list entries`() {
        val uuid = Uuid.random()
        val first = File(folder.root, "${uuid}_first.wav").apply { writeBytes(ByteArray(44)) }
        val second = File(folder.root, "${uuid}_second.wav").apply { writeBytes(ByteArray(44)) }

        val recordings = readRecordings(folder.root)

        assertEquals(2, recordings.size)
        assertEquals(setOf(uuid), recordings.map { it.uuid }.toSet())
        assertEquals(setOf(first.name, second.name), recordings.map { it.file.name }.toSet())
    }

    @Test
    fun `no folder yet is no recordings`() {
        assertTrue(readRecordings(File(folder.root, "missing")).isEmpty())
    }
}
