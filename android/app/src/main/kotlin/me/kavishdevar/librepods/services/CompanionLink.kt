package me.kavishdevar.librepods.services

import android.bluetooth.BluetoothDevice
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.util.Log
import androidx.core.content.edit

private const val TAG = "CompanionLink"

/**
 * Android 17 lets an app connect and disconnect a Bluetooth device only after the user linked the
 * two in a system dialog. The dialog is shown once per device: whoever declines still gets the
 * older profile calls.
 */
class CompanionLink(private val context: Context) {
    private val manager = context.getSystemService(CompanionDeviceManager::class.java)
    private val asked = context.getSharedPreferences("companion", Context.MODE_PRIVATE)

    private fun isLinked(address: String) = manager?.myAssociations.orEmpty()
        .any { it.deviceMacAddress?.toString().equals(address, ignoreCase = true) }

    /** Call with an activity in the foreground. [then] runs once the question is settled. */
    fun ensure(device: BluetoothDevice, then: () -> Unit = {}) {
        val address = device.address
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN || manager == null ||
            asked.getBoolean(address, false) || isLinked(address)
        ) return then()

        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
            .setSingleDevice(true)
            .build()
        try {
            manager.associate(request, context.mainExecutor, object : CompanionDeviceManager.Callback() {
                override fun onAssociationPending(intentSender: IntentSender) {
                    try {
                        context.startIntentSender(intentSender, null, 0, 0, 0)
                        asked.edit { putBoolean(address, true) }
                    } catch (e: Exception) {
                        Log.w(TAG, "couldn't show the link dialog", e)
                        then()
                    }
                }

                override fun onAssociationCreated(associationInfo: AssociationInfo) = then()

                override fun onFailure(error: CharSequence?) {
                    Log.w(TAG, "not linked: $error")
                    then()
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "couldn't ask to link the device", e)
            then()
        }
    }
}
