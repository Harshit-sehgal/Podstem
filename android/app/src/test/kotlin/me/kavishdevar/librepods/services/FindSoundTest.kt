package me.kavishdevar.librepods.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FindSoundTest {
    private fun ShortArray.channel(offset: Int) = filterIndexed { i, _ -> i % 2 == offset }

    @Test
    fun `each side only plays on its own channel`() {
        val left = findChirp(left = true, right = false)
        assertTrue(left.channel(0).any { it > 20_000 })
        assertTrue(left.channel(1).all { it == 0.toShort() })

        val right = findChirp(left = false, right = true)
        assertTrue(right.channel(0).all { it == 0.toShort() })
        assertEquals(left.channel(0), right.channel(1))
    }
}
