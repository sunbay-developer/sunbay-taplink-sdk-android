package com.sunmi.tapro.taplink.communication.logstore

import java.util.TimeZone

/** 待留存的一条日志，在调用方线程入队时捕获 pid、tid 与时间。 */
class SdkLogEntry(
    val timeMillis: Long,
    val priority: Int,
    val pid: Int,
    val tid: Long,
    val tag: String,
    val message: String,
) {
    /** 估算占用字节数，用于队列与预缓冲的字节上限。 */
    val approxBytes: Int get() = (tag.length + message.length) * 2 + 64
}

/**
 * 日志行格式化（R7③）。
 *
 * 行格式：`yyyy-MM-dd HH:mm:ss.SSS <LEVEL> <pid>-<tid>/<TAG>: <message>`，UTF-8，格式化固定 `Locale.ROOT`。
 * 多行消息原样保留（已知限制：消息内换行可伪造行）；单条消息超过 64KB 字符截断并标注。
 */
object SdkLogFormatter {

    /** 单条消息字符上限。 */
    const val MAX_MESSAGE_CHARS = 64 * 1024

    /**
     * 格式化一条日志（以换行结尾）。
     *
     * @param entry 日志条目
     * @param timeZone 时间戳所用时区
     * @return 完整一行文本
     */
    @JvmStatic
    fun format(entry: SdkLogEntry, timeZone: TimeZone): String {
        val message = if (entry.message.length > MAX_MESSAGE_CHARS) {
            entry.message.substring(0, MAX_MESSAGE_CHARS) +
                "…[truncated ${entry.message.length - MAX_MESSAGE_CHARS} chars]"
        } else {
            entry.message
        }
        return SdkLogDates.timestampOf(entry.timeMillis, timeZone) + " " + levelLetter(entry.priority) + " " +
            entry.pid + "-" + entry.tid + "/" + entry.tag + ": " + message + "\n"
    }

    /** 优先级转级别字母；未知值用 `?`。 */
    private fun levelLetter(priority: Int): String = when (priority) {
        2 -> "V"
        3 -> "D"
        4 -> "I"
        5 -> "W"
        6 -> "E"
        else -> "?"
    }
}
