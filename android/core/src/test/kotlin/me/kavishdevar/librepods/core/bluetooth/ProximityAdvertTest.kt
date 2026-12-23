package me.kavishdevar.librepods.core.bluetooth

import me.kavishdevar.librepods.core.bluetooth.ble.NearestAdvertiser
import me.kavishdevar.librepods.core.bluetooth.ble.ProximityAdvert
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ComponentStatus
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The captures come from the CAPod project's test suite (GPL-3.0).
class ProximityAdvertTest {
    private val bothWorn = "07190124200B998F110004BDA73BFF2D8A3CAF9B1A7C74B7A9D1C3".hexToByteArray()
    private val leftWornRightInCase = "0719012420 53AA98320005490AB8BF8E29D870120DA70CCE775600".replace(" ", "").hexToByteArray()

    private fun ProximityAdvert.battery(component: BatteryComponent): Battery? = batteries.find { it.component == component }

    @Test
    fun `both buds worn`() {
        val advert = assertNotNull(ProximityAdvert.parse(bothWorn))
        assertEquals(AirPodsModel.AIRPODS_PRO_2_USBC, advert.model)
        assertEquals(ComponentStatus.IN_EAR, advert.left)
        assertEquals(ComponentStatus.IN_EAR, advert.right)
        assertEquals(90, advert.battery(BatteryComponent.LEFT)?.level)
        assertEquals(90, advert.battery(BatteryComponent.RIGHT)?.level)
        assertNull(advert.battery(BatteryComponent.CASE))
        assertEquals(AccessoryState.Idle, advert.state)
        assertNull(advert.lidOpen)
    }

    @Test
    fun `the charging bud is the one in the case, not the worn one`() {
        val advert = assertNotNull(ProximityAdvert.parse(leftWornRightInCase))
        assertEquals(ComponentStatus.IN_EAR, advert.left)
        assertEquals(ComponentStatus.IN_CASE, advert.right)
        assertEquals(BatteryStatus.NOT_CHARGING, advert.battery(BatteryComponent.LEFT)?.status)
        assertEquals(BatteryStatus.CHARGING, advert.battery(BatteryComponent.RIGHT)?.status)
        assertEquals(80, advert.battery(BatteryComponent.CASE)?.level)
        assertEquals(true, advert.lidOpen)
    }

    @Test
    fun `lid bit set means closed`() {
        val closed = leftWornRightInCase.copyOf().also { it[8] = 0x3A }
        assertEquals(false, ProximityAdvert.parse(closed)?.lidOpen)
    }

    @Test
    fun `the encrypted part gives exact levels`() {
        val key = ByteArray(16) { it.toByte() }
        val plain = ByteArray(16).also {
            it[1] = 73 // primary bud: right, not charging
            it[2] = (0x80 or 41).toByte() // left, charging
            it[3] = 0xFF.toByte() // case unknown: the coarse value stays
        }
        val cipher = Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")) }
        val advert = assertNotNull(ProximityAdvert.parse(leftWornRightInCase.copyOf(11) + cipher.doFinal(plain), key))
        assertEquals(73, advert.battery(BatteryComponent.RIGHT)?.level)
        assertEquals(41, advert.battery(BatteryComponent.LEFT)?.level)
        assertEquals(BatteryStatus.CHARGING, advert.battery(BatteryComponent.LEFT)?.status)
        assertEquals(80, advert.battery(BatteryComponent.CASE)?.level)
    }

    @Test
    fun `short, foreign and pairing mode data is refused`() {
        for (size in 0 until 27) assertNull(ProximityAdvert.parse(bothWorn.copyOf(size)))
        assertNull(ProximityAdvert.parse(bothWorn.copyOf().also { it[0] = 0x10 }))
        assertNull(ProximityAdvert.parse(bothWorn.copyOf().also { it[2] = 0x00 }))
    }

    @Test
    fun `follows the nearest advertiser and lets go once it is silent`() {
        val near = MacAddress("40:00:00:00:00:01")
        val other = MacAddress("40:00:00:00:00:02")
        val tracker = NearestAdvertiser()
        assertFalse(tracker.accept(near, rssi = -85, now = 0))
        assertTrue(tracker.accept(near, rssi = -50, now = 0))
        assertTrue(tracker.accept(near, rssi = -80, now = 1_000), "a followed advertiser may fade")
        assertFalse(tracker.accept(other, rssi = -50, now = 2_000))
        assertTrue(tracker.accept(other, rssi = -50, now = 12_000))
        assertFalse(tracker.accept(near, rssi = -50, now = 12_500))
    }
}
