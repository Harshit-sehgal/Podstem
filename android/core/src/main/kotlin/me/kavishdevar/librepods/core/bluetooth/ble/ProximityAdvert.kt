package me.kavishdevar.librepods.core.bluetooth.ble

import android.annotation.SuppressLint
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.data.apple.DeviceColor
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ComponentStatus
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * What AirPods broadcast about themselves over BLE, to anyone. The first eleven bytes are public
 * and give battery in steps of 10 %; the last sixteen need the device's key and give exact levels.
 *
 * Layout (after the company ID): type 0x07, length, paired flag, model (2), status, bud battery
 * nibbles, charging flags + case battery, lid, color, host state, encrypted block (16).
 */
class ProximityAdvert private constructor(
    val model: AirPodsModel,
    val primaryLeft: Boolean,
    val left: ComponentStatus,
    val right: ComponentStatus,
    val batteries: Set<Battery>,
    /** Null when the sending bud can't know: it is outside the case and reports a stale lid. */
    val lidOpen: Boolean?,
    val color: DeviceColor,
    val state: AccessoryState,
    val sourceCount: Int,
) {
    val anyInCase = left == ComponentStatus.IN_CASE || right == ComponentStatus.IN_CASE

    companion object {
        private const val SIZE = 27
        private const val ENCRYPTED_SIZE = 16

        private val models = mapOf(
            0x0220 to AirPodsModel.AIRPODS_1,
            0x0F20 to AirPodsModel.AIRPODS_2,
            0x1320 to AirPodsModel.AIRPODS_3,
            0x1920 to AirPodsModel.AIRPODS_4,
            0x1B20 to AirPodsModel.AIRPODS_4_ANC,
            0x3620 to AirPodsModel.AIRPODS_5,
            0x3020 to AirPodsModel.AIRPODS_5_WCC,
            0x0E20 to AirPodsModel.AIRPODS_PRO_1,
            0x1420 to AirPodsModel.AIRPODS_PRO_2_LIGHTNING,
            0x2420 to AirPodsModel.AIRPODS_PRO_2_USBC,
            0x2720 to AirPodsModel.AIRPODS_PRO_3,
            0x0A20 to AirPodsModel.AIRPODS_MAX_LIGHTNING,
            0x1F20 to AirPodsModel.AIRPODS_MAX_USBC,
            0x2D20 to AirPodsModel.AIRPODS_MAX_2,
        )

        fun parse(data: ByteArray, encKey: ByteArray? = null): ProximityAdvert? {
            if (data.size < SIZE || data[0] != 0x07.toByte() || data[2] != 0x01.toByte()) return null
            fun u8(index: Int) = data[index].toInt() and 0xFF
            fun bit(value: Int, index: Int) = value shr index and 1 == 1

            val status = u8(5)
            val primaryLeft = bit(status, 5)
            val senderInCase = bit(status, 6)
            val oneInCase = bit(status, 4)
            val bothInCase = bit(status, 2)

            val leftIsSender = primaryLeft xor senderInCase
            val leftInEar = bit(status, if (leftIsSender) 1 else 3)
            val rightInEar = bit(status, if (leftIsSender) 3 else 1)

            val exact = encKey?.let { decrypt(data, it) }
            val chargingFlags = u8(7) shr 4
            val now = System.currentTimeMillis()

            // exactIndex: byte in the decrypted block; coarse: 0..10, or 15 for unknown
            fun battery(component: BatteryComponent, exactIndex: Int, coarse: Int, coarseCharging: Boolean): Battery? {
                val raw = exact?.get(exactIndex)?.toInt()?.and(0xFF)
                val exactLevel = raw?.and(0x7F)?.takeIf { raw != 0xFF && it <= 100 }
                val level = exactLevel ?: coarse.takeIf { it <= 10 }?.times(10) ?: return null
                val charging = if (exactLevel != null) bit(raw, 7) else coarseCharging
                return Battery(
                    component = component,
                    level = level,
                    status = if (charging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING,
                    source = BatterySource.BUDS_ADVERT,
                    timestamp = now
                )
            }

            // the primary bud comes first in the block, and in the low nibble / bit
            val primary = battery(if (primaryLeft) BatteryComponent.LEFT else BatteryComponent.RIGHT, 1, u8(6) and 0x0F, bit(chargingFlags, 0))
            val secondary = battery(if (primaryLeft) BatteryComponent.RIGHT else BatteryComponent.LEFT, 2, u8(6) shr 4, bit(chargingFlags, 1))
            val case = battery(BatteryComponent.CASE, 3, u8(7) and 0x0F, bit(chargingFlags, 2))
            val batteries = setOfNotNull(primary, secondary, case)

            fun statusOf(component: BatteryComponent, inEar: Boolean, otherInEar: Boolean): ComponentStatus {
                val charging = batteries.find { it.component == component }?.status == BatteryStatus.CHARGING
                return when {
                    inEar -> ComponentStatus.IN_EAR
                    // a full bud doesn't charge, so with one bud worn and one in the case it's this one
                    bothInCase || charging || ((oneInCase || senderInCase) && otherInEar) -> ComponentStatus.IN_CASE
                    else -> ComponentStatus.OUT_OF_EAR
                }
            }

            return ProximityAdvert(
                model = models[(u8(3) shl 8) or u8(4)] ?: AirPodsModel.UNKNOWN,
                primaryLeft = primaryLeft,
                left = statusOf(BatteryComponent.LEFT, leftInEar, rightInEar),
                right = statusOf(BatteryComponent.RIGHT, rightInEar, leftInEar),
                batteries = batteries,
                lidOpen = if (senderInCase || bothInCase) !bit(u8(8), 3) else null,
                color = DeviceColor.fromProximity(data[9]),
                state = AccessoryState.fromProximity(data[10]),
                sourceCount = AccessoryState.sourceCountFromProximity(data[10])
            )
        }

        private fun decrypt(data: ByteArray, key: ByteArray): ByteArray? = try {
            @SuppressLint("GetInstance")
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
            cipher.doFinal(data, data.size - ENCRYPTED_SIZE, ENCRYPTED_SIZE)
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Picks whose adverts to believe when we have no key to recognise our own AirPods by: the first one
 * heard close by, until it goes silent (the address also changes every quarter of an hour).
 */
// ponytail: distance is the only evidence, so someone else's AirPods right next to the phone can
// win while ours are silent. Exact identity needs the key, which only the accessory protocol gives.
class NearestAdvertiser(private val minRssi: Int = -65, private val silenceMs: Long = 10_000) {
    private var current: MacAddress? = null
    private var lastSeen = 0L

    fun accept(mac: MacAddress, rssi: Int, now: Long): Boolean {
        if (mac != current) {
            if (rssi < minRssi || (current != null && now - lastSeen < silenceMs)) return false
            current = mac
        }
        lastSeen = now
        return true
    }
}
