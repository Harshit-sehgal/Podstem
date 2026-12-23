package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import android.util.Log
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.bluetooth.aacp.types.Opcode
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.PacketDestination

private const val TAG = "BatteryInfoPacket"

data class BatteryInfoPacket(
    val batteries: Set<Battery>,
    override val payload: ByteArray,
): AACPPacket {
    override val destination: PacketDestination = PacketDestination.HOST

    override val type: AACPPacketType = AACPPacketType.MESSAGE
    override val service: Byte = 0x04

    override val opcode: Opcode = MessageOpcode.BATTERY_INFO

    companion object {
        fun parse(
            packet: ByteArray,
        ): BatteryInfoPacket {
            val payload = packet.sliceArray(6 until packet.size)

            var offset = 0
            val batteryCount = payload[offset].toInt()
            val batteries = mutableSetOf<Battery>()
            offset += 1
            repeat(batteryCount) {
                if (offset + 4 > payload.size) return@repeat
                val level = payload[offset + 2].toInt()
                // the AirPods send -1 or 127 for a level they don't know
                if (level in 0..100) {
                    try {
                        val component = BatteryComponent.fromAirPodsByte(payload[offset])
                        val status = BatteryStatus.fromAirPodsByte(payload[offset + 3])
                        batteries.add(Battery(component, level, status, BatterySource.AACP, System.currentTimeMillis()))
                    } catch (e: IllegalArgumentException) {
                        Log.w(TAG, "skipping battery entry: ${e.message}")
                    }
                }
                offset += 5
            }
            Log.i(TAG, "parsed Battery Info: $batteries")

            return BatteryInfoPacket(batteries, payload)
        }
    }
}
