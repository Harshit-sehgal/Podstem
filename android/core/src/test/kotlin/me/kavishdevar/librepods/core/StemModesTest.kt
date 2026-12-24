package me.kavishdevar.librepods.core

import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.stemModes
import me.kavishdevar.librepods.core.devices.toggleStemMode
import kotlin.test.Test
import kotlin.test.assertEquals

class StemModesTest {
    @Test
    fun `turning one mode off for the first time keeps the others`() {
        val before = stemModes(stored = null, AirPodsModel.AIRPODS_PRO_3)
        assertEquals(0x0E, before) // noise cancellation, transparency, adaptive
        assertEquals(0x0A, toggleStemMode(before, 0x04))
    }

    @Test
    fun `pairs without adaptive audio start with the two modes they have`() {
        assertEquals(0x06, stemModes(stored = null, AirPodsModel.AIRPODS_PRO_1))
    }

    @Test
    fun `a stored choice wins and never drops below two modes`() {
        assertEquals(0x0A, stemModes(stored = 0x0A, AirPodsModel.AIRPODS_PRO_3))
        assertEquals(0x0A, toggleStemMode(0x0A, 0x02))
        assertEquals(0x0E, toggleStemMode(0x0A, 0x04))
    }
}
