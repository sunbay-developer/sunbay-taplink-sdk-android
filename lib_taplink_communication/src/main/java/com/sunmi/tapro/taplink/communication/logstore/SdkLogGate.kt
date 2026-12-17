package com.sunmi.tapro.taplink.communication.logstore

/**
 * SDK 日志门控的纯逻辑（SPEC-SDK-LOG-PULL-001 R2）。
 *
 * “是否输出 logcat”与“是否留存”是两个互相独立的判定：前者由 `LogUtil.LEVEL` 决定，
 * 后者只看日志自身级别（INFO 及以上留存），与 `logEnabled`/`LEVEL` 无关。
 * 优先级数值沿用 `android.util.Log`（VERBOSE=2 … ERROR=6），此处不依赖 Android 类以便 JVM 单测。
 */
object SdkLogGate {

    /** 留存阈值：INFO（含）以上才留存。 */
    const val RETENTION_MIN_PRIORITY = 4

    /**
     * 判断某优先级的日志是否需要留存。
     *
     * @param priority 日志优先级（`android.util.Log` 数值）
     * @return INFO、WARN、ERROR 返回 true；VERBOSE、DEBUG 及未知低值返回 false
     */
    @JvmStatic
    fun shouldRetain(priority: Int): Boolean = priority >= RETENTION_MIN_PRIORITY

    /**
     * 判断某优先级的日志是否需要输出到 logcat。
     *
     * @param currentLevel 当前 `LogUtil.LEVEL`（低于该级别的日志不打印）
     * @param priority 日志优先级
     * @return `currentLevel <= priority` 时为 true
     */
    @JvmStatic
    fun shouldPrintLogcat(currentLevel: Int, priority: Int): Boolean = currentLevel <= priority
}
