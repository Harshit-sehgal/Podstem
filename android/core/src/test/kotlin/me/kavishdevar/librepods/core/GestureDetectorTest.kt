package me.kavishdevar.librepods.core

import me.kavishdevar.librepods.core.utils.GestureDetector
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GestureDetectorTest {
    /** Time in ms, nodding and shaking speed in rad/s. */
    private fun detect(samples: List<Triple<Long, Float, Float>>): Boolean? {
        val detector = GestureDetector()
        return samples.firstNotNullOfOrNull { (time, vertical, horizontal) -> detector.analyze(vertical, horizontal, time) }
    }

    /** What the AirPods send while a call rings: about nine reports a second. */
    private fun swings(count: Int, halfCycleMs: Int, peak: Float, nod: Boolean) =
        (0L..(count * halfCycleMs + 400L) step 111L).map { time ->
            val speed = if (time < count * halfCycleMs) peak * sin(PI * (time + 40) / halfCycleMs).toFloat() else 0f
            if (nod) Triple(time, speed, speed * 0.2f) else Triple(time, speed * 0.2f, speed)
        }

    @Test
    fun `a shake recorded during a call is a no`() {
        val recorded = listOf(
            Triple(7154L, 0.09f, 0.61f), Triple(7355L, -0.28f, -1.65f), Triple(7556L, 0.39f, 2.24f),
            Triple(7756L, -0.12f, -1.04f), Triple(7957L, 0.01f, -0.05f), Triple(8158L, 0.02f, 0.02f),
        )
        assertEquals(false, detect(recorded))
    }

    @Test
    fun `looking aside and back, recorded during a call, is no answer`() {
        val recorded = listOf(
            Triple(5064L, -0.04f, 0.28f), Triple(5225L, 0.31f, 1.78f), Triple(5426L, -0.14f, -0.94f),
            Triple(5626L, -0.12f, -0.58f), Triple(5827L, -0.18f, -0.43f), Triple(5948L, 0.16f, -0.11f),
            Triple(6149L, -0.04f, -0.11f), Triple(6350L, -0.19f, -0.04f),
        )
        assertNull(detect(recorded))
    }

    @Test
    fun `nodding or shaking twice is understood at the slow report rate of a call`() {
        for (halfCycle in listOf(200, 250, 300, 400)) {
            assertEquals(true, detect(swings(4, halfCycle, 1.8f, nod = true)), "nod, $halfCycle ms")
            assertEquals(false, detect(swings(4, halfCycle, 1.8f, nod = false)), "shake, $halfCycle ms")
        }
    }

    @Test
    fun `a single nod recorded during a call is a yes`() {
        val first = listOf(
            Triple(3818L, -0.09f, 0.10f), Triple(4039L, -1.96f, 0.49f), Triple(4260L, 1.25f, -0.11f),
            Triple(4370L, 1.12f, -0.09f), Triple(4481L, 0.36f, -0.06f), Triple(4591L, 0.00f, 0.07f),
        )
        val second = listOf(
            Triple(13483L, 0.16f, -0.24f), Triple(13704L, -1.43f, 0.35f), Triple(13815L, -0.77f, 0.17f),
            Triple(13925L, 0.47f, -0.04f), Triple(14036L, 0.56f, -0.02f), Triple(14146L, 0.43f, -0.03f),
            Triple(14257L, 0.08f, -0.01f), Triple(14478L, -0.02f, 0.04f),
        )
        assertEquals(true, detect(first), "first")
        assertEquals(true, detect(second), "second")
    }

    @Test
    fun `a single shake recorded during a call is a no`() {
        val recordings = listOf(
            listOf(
            Triple(7455L, -0.02f, 0.03f), Triple(7666L, -0.00f, 0.62f), Triple(7776L, -1.25f, -4.19f),
            Triple(7887L, 0.30f, 2.78f), Triple(7997L, 0.25f, 0.88f), Triple(8103L, -0.07f, -0.42f),
            Triple(8208L, 0.02f, -0.11f), Triple(8319L, -0.01f, -0.06f),
            ),
            listOf(
            Triple(9203L, 0.01f, -0.02f), Triple(9314L, -0.01f, -0.02f), Triple(9424L, -0.11f, -0.47f),
            Triple(9645L, 0.43f, 2.81f), Triple(9866L, -0.64f, -2.71f), Triple(10077L, 0.21f, 0.82f),
            Triple(10188L, 0.00f, 0.10f), Triple(10298L, 0.02f, 0.01f),
            ),
            listOf(
            Triple(15031L, -0.01f, 0.03f), Triple(15131L, -0.06f, -0.12f), Triple(15242L, -0.44f, -1.19f),
            Triple(15352L, 0.05f, 1.56f), Triple(15463L, 0.19f, 0.81f), Triple(15684L, -0.01f, -0.66f),
            Triple(15905L, 0.06f, 0.27f),
            ),
        )
        recordings.forEachIndexed { index, recorded -> assertEquals(false, detect(recorded), "recording $index") }
    }

    @Test
    fun `looking down at the phone and up again is no answer`() {
        val down = swings(1, 300, -1.8f, nod = true).filter { it.first <= 300 }
        val up = swings(1, 300, 1.8f, nod = true).map { it.copy(first = it.first + 900) }
        assertNull(detect(down + up))
    }

    @Test
    fun `the bobbing of a walk is no answer`() {
        assertNull(detect(swings(20, 250, 0.7f, nod = true)))
    }
}
