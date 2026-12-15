package com.sunmi.tapro.taplink.communication.interfaces.recovery

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager

/** Read-only selection from CURRENT enumeration. Never trusts a detached object's permission. */
internal object UsbRecoveryPrerequisites {
    data class Selection(val result: RecoveryPrereqResult, val device: UsbDevice? = null)

    fun select(manager: UsbManager, original: UsbDevice?, originalSerial: String?): Selection {
        if (original == null) return Selection(RecoveryPrereqResult.Denied("No bound USB device for recovery"))
        val devices = manager.deviceList.values.toList()
        val sameModel = devices.filter { it.vendorId == original.vendorId && it.productId == original.productId }
        fun permitted(device: UsbDevice) = try { manager.hasPermission(device) } catch (_: Exception) { false }
        fun serial(device: UsbDevice) = try { device.serialNumber } catch (_: Exception) { null }

        // AOA can re-enumerate under a different VID/PID; a readable original serial remains valid.
        val sameSerial = if (originalSerial.isNullOrBlank()) emptyList()
            else devices.filter { permitted(it) && serial(it) == originalSerial }
        if (sameSerial.size == 1) return Selection(RecoveryPrereqResult.Available, sameSerial.single())
        if (sameSerial.size > 1) return Selection(RecoveryPrereqResult.Denied("Ambiguous USB recovery identity"))
        if (sameModel.isEmpty()) return Selection(RecoveryPrereqResult.WaitingForDevice)
        if (sameModel.any { !permitted(it) }) {
            return Selection(RecoveryPrereqResult.Denied("USB permission required (authorization-required); recovery must not prompt/grant"))
        }
        if (!originalSerial.isNullOrBlank() || sameModel.size != 1) {
            return Selection(RecoveryPrereqResult.Denied("Original USB terminal identity not confirmed"))
        }
        // With no USB serial, the established terminal-control anchor still has to validate AFTER
        // handshake. This is transport selection only; VID/PID never establishes recovery success.
        return Selection(RecoveryPrereqResult.Available, sameModel.single())
    }
}
