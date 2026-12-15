package com.sunmi.tapro.taplink.sdk.manager

import android.os.SystemClock

/** Production clock backed by [SystemClock.elapsedRealtime]. */
internal class SystemRecoveryClock : RecoveryClock {
    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
}
