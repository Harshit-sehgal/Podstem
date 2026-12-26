package me.kavishdevar.librepods.core.bluetooth

import me.kavishdevar.librepods.core.bluetooth.aacp.packet.AudioSourcePacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.BatteryInfoPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.ConnectedDevicesPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.RenamePacket
import me.kavishdevar.librepods.core.bluetooth.aacp.parseCapabilities
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AudioSourceType
import me.kavishdevar.librepods.core.bluetooth.aacp.types.Capability
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class AacpParsingTest {
    @Test
    fun `simulated left bud charges while right and case keep their levels`() {
        val fixture = requireNotNull(javaClass.getResource("/simulator-battery.hex"))
        val batteries = BatteryInfoPacket.parse(fixture.readText().trim().hexToByteArray())
            .batteries.associateBy { it.component }
        assertEquals(15, batteries.getValue(BatteryComponent.LEFT).level)
        assertEquals(BatteryStatus.CHARGING, batteries.getValue(BatteryComponent.LEFT).status)
        assertEquals(81, batteries.getValue(BatteryComponent.RIGHT).level)
        assertEquals(57, batteries.getValue(BatteryComponent.CASE).level)
    }

    private fun bytes(hex: String) = hex.replace(" ", "").hexToByteArray()

    @Test
    fun `an unknown capability keeps the ones before it`() {
        // count 3: hearing aid = 1, unknown 0x7E, heart rate = 1
        val parsed = parseCapabilities(bytes("03 22 01 7E 01 26 01"))
        assertEquals(setOf(Capability.HEARING_AID), parsed.map { it.capability }.toSet())
    }

    @Test
    fun `a truncated capability list keeps the complete entries`() {
        assertEquals(setOf(Capability.HEARING_AID), parseCapabilities(bytes("02 22 01 03 00")).map { it.capability }.toSet())
        assertEquals(emptySet(), parseCapabilities(byteArrayOf()))
    }

    @Test
    fun `audio source address is little endian on the wire`() {
        val packet = AudioSourcePacket.parse(bytes("04 00 04 00 0E 00 66 55 44 33 22 11 02"))
        assertEquals(MacAddress("11:22:33:44:55:66"), packet.audioSource.mac)
        assertEquals(AudioSourceType.MEDIA, packet.audioSource.type)
    }

    @Test
    fun `impossible and unknown battery entries are dropped, the rest survive`() {
        // right 100 %, left -1, an unknown component, case 55 %
        val packet = BatteryInfoPacket.parse(
            bytes("04 00 04 00 04 00 04 02 01 64 02 01 04 01 FF 02 01 77 01 10 02 01 08 01 37 01 01")
        )
        assertEquals(
            mapOf(BatteryComponent.RIGHT to 100, BatteryComponent.CASE to 55),
            packet.batteries.associate { it.component to it.level }
        )
    }

    @Test
    fun `a truncated battery packet keeps complete entries`() {
        val packet = BatteryInfoPacket.parse(bytes("04 00 04 00 04 00 02 02 01 64 02 01 04 01"))
        assertEquals(setOf(BatteryComponent.RIGHT), packet.batteries.map { it.component }.toSet())
    }

    @Test
    fun `a connected devices packet without a count is refused`() {
        assertEquals(true, runCatching { ConnectedDevicesPacket.parse(bytes("04 00 04 00 2E 00 01 00")) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `rename sends the length of the name in bytes, little endian, then the name`() {
        val expected = byteArrayOf(0x01, 0x05, 0x00) + "Jos\u00e9".toByteArray()
        assertEquals(expected.toList(), RenamePacket.create("Jos\u00e9").payload.toList())
    }
}
