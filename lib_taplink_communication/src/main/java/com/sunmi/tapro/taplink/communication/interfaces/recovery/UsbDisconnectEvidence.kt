package com.sunmi.tapro.taplink.communication.interfaces.recovery

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager

/** Positive physical-detach evidence; a transport error or failed enumeration is insufficient. */
internal class UsbDisconnectEvidence {
    @Volatile private var detachedDevice: UsbDevice? = null

    fun onConnected() { detachedDevice = null }

    fun onDetached(device: UsbDevice?, bound: UsbDevice?): Boolean {
        if (!sameAttachment(device, bound)) return false
        detachedDevice = device
        return true
    }

    fun isDetached(manager: UsbManager, bound: UsbDevice?): Boolean {
        if (bound == null) return false
        if (sameAttachment(detachedDevice, bound)) return true
        return try {
            manager.deviceList.values.none { sameAttachment(it, bound) }
        } catch (_: Exception) {
            // Unknown presence retains normal communication-fault recovery eligibility.
            false
        }
    }

    private fun sameAttachment(a: UsbDevice?, b: UsbDevice?): Boolean =
        a != null && b != null && a.deviceName == b.deviceName && a.deviceId == b.deviceId &&
            a.vendorId == b.vendorId && a.productId == b.productId
}
