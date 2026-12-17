package com.sunmi.tapro.taplink.sdk.manager

import com.sunmi.tapro.taplink.communication.TaplinkServiceKernel

/** Session-owned access during migration of the existing Android transport implementations. */
internal interface ServiceKernelAccess {
    fun current(): TaplinkServiceKernel?
}

/** Preserves the existing internal constructor for legacy callers and recovery fixtures. */
internal object LegacyServiceKernelAccess : ServiceKernelAccess {
    override fun current(): TaplinkServiceKernel? = TaplinkServiceKernel.getInstance()
}

internal class SessionServiceKernelAccess(private val kernel: TaplinkServiceKernel) : ServiceKernelAccess {
    override fun current(): TaplinkServiceKernel = kernel
}
