package com.sunmi.tapro.taplink.communication.logstore

/**
 * Provider 调用方校验（R9）。
 *
 * 把“取调用方包名”抽成可注入函数，便于在 JVM 单测中伪造调用方；Provider 在 Binder 事务线程同步调用
 * `getCallingPackage()` 并传入。只做包名精确 `equals`，不使用 `startsWith`/`contains`，
 * 也不使用 `getCallingPackageUnchecked`。
 *
 * @property callerProvider 返回当前 Binder 调用方包名；本进程直调等场景可能为 null
 * @property allowedPackage 允许访问的包名，固定为 Tapro
 */
class SdkLogCallerGuard(
    private val callerProvider: () -> String?,
    private val allowedPackage: String = TAPRO_PACKAGE,
) {

    /** 当前调用方是否被允许。 */
    fun isAllowed(): Boolean = callerProvider() == allowedPackage

    /**
     * 校验调用方；不被允许时抛 [SecurityException]（消息不含文件信息，避免泄漏）。
     */
    fun enforce() {
        if (!isAllowed()) throw SecurityException("Caller is not permitted to read SDK logs")
    }

    companion object {
        /** Tapro 包名（SDK 白名单固定值，共同契约 Q-10）。 */
        const val TAPRO_PACKAGE = "com.sunmi.tapro"
    }
}
