package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.core.devices.AirPodsModel
import org.junit.Assert.assertEquals
import org.junit.Test

class ListeningModesTest {
    @Test
    fun `first generation always has an off mode`() {
        assertEquals(listOf(1, 3, 2), listeningModes(AirPodsModel.AIRPODS_PRO_1, allowOff = null))
        assertEquals(listOf(1, 3, 2), listeningModes(AirPodsModel.AIRPODS_PRO_1, allowOff = 2))
    }

    @Test
    fun `newer pairs have an off mode only when it is allowed`() {
        assertEquals(listOf(3, 4, 2), listeningModes(AirPodsModel.AIRPODS_PRO_3, allowOff = null))
        assertEquals(listOf(3, 4, 2), listeningModes(AirPodsModel.AIRPODS_PRO_3, allowOff = 2))
        assertEquals(listOf(1, 3, 4, 2), listeningModes(AirPodsModel.AIRPODS_PRO_3, allowOff = 1))
    }

    @Test
    fun `pairs without noise control have no modes`() {
        assertEquals(emptyList<Int>(), listeningModes(AirPodsModel.AIRPODS_2, allowOff = null))
    }
}
