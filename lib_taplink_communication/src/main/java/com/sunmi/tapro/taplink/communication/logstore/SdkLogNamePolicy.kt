package com.sunmi.tapro.taplink.communication.logstore

import java.io.File
import java.io.IOException

/**
 * 留存文件命名、解析与安全解析（R7⑤、R12、R13，spec §3.3）。
 *
 * 文件名形如 `taplink-sdk_2026-11-09_01.log`；SDK 运行于非默认进程时追加 `_<processTag>`。
 */
object SdkLogNamePolicy {

    /** 留存目录名（位于 `noBackupFilesDir` 下）。 */
    const val DIR_NAME = "taplink_sdk_logs"

    /** 序号上限；用尽后当日停止新增留存。 */
    const val MAX_SEQ = 999

    private const val MAX_TAG_LENGTH = 32
    private const val EMPTY_TAG_FALLBACK = "proc"

    /** spec §3.3 的白名单正则。 */
    private val NAME_REGEX =
        Regex("^taplink-sdk_(\\d{4}-\\d{2}-\\d{2})_(\\d{2,3})(?:_([A-Za-z0-9]{1,32}))?\\.log$")

    /** 解析后的文件名组成。 */
    data class Parsed(val day: String, val seq: Int, val processTag: String?)

    /**
     * 构造留存文件名。
     *
     * @param day 留存日期 `yyyy-MM-dd`
     * @param seq 当日序号，1..[MAX_SEQ]；不足两位补零
     * @param processTag 非默认进程的标签；默认进程为 null
     * @return 文件名
     */
    @JvmStatic
    fun build(day: String, seq: Int, processTag: String?): String {
        require(seq in 1..MAX_SEQ) { "seq out of range: $seq" }
        val seqText = if (seq < 100) String.format(java.util.Locale.ROOT, "%02d", seq) else seq.toString()
        val tagPart = if (processTag.isNullOrEmpty()) "" else "_$processTag"
        return "taplink-sdk_${day}_$seqText$tagPart.log"
    }

    /**
     * 解析文件名；不匹配白名单正则返回 null。
     *
     * @param name 候选文件名
     * @return 解析结果；非法名称为 null
     */
    @JvmStatic
    fun parse(name: String): Parsed? {
        val match = NAME_REGEX.matchEntire(name) ?: return null
        val seq = match.groupValues[2].toIntOrNull() ?: return null
        if (seq !in 1..MAX_SEQ) return null
        val tag = match.groupValues[3].ifEmpty { null }
        return Parsed(match.groupValues[1], seq, tag)
    }

    /**
     * 由进程名生成进程标签。
     *
     * 默认进程（进程名等于包名，或无法读取）返回 null；否则取冒号后的后缀（无冒号取整名），
     * 删去非 `[A-Za-z0-9]` 字符，截断为 32 字符，为空则用 `proc`。
     *
     * @param processName 当前进程名（读取 `/proc/self/cmdline`）
     * @param packageName 应用包名
     * @return 进程标签；默认进程为 null
     */
    @JvmStatic
    fun processTagOf(processName: String?, packageName: String): String? {
        if (processName.isNullOrEmpty() || processName == packageName) return null
        val suffix = if (processName.contains(':')) processName.substringAfter(':') else processName
        val cleaned = suffix.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' }.take(MAX_TAG_LENGTH)
        return cleaned.ifEmpty { EMPTY_TAG_FALLBACK }
    }

    /**
     * 从 URI 路径段取出文件名；路径段必须恰为 [`files`, name]。
     *
     * 路径段由 `Uri.getPathSegments()` 提供（已解码一次），此处不得再次解码。
     *
     * @param segments URI 路径段
     * @return 文件名；不符合形状返回 null
     */
    @JvmStatic
    fun nameFromSegments(segments: List<String>): String? =
        if (segments.size == 2 && segments[0] == "files") segments[1] else null

    /**
     * 安全解析留存文件。
     *
     * 先按白名单正则校验名称，再对留存目录与目标文件各取 canonical 路径，要求
     * `canonical(目标) == canonical(目录)/name`（即最终分量不是符号链接且文件位于目录内；
     * 两侧均 canonical，故目录路径自身含符号链接时合法文件不被误拒），且为普通文件。
     *
     * @param dir 留存目录
     * @param name 候选文件名
     * @return canonical 文件；任一校验不通过返回 null（调用方统一按“文件不存在”处理）
     */
    @JvmStatic
    fun resolveSafely(dir: File, name: String): File? {
        if (parse(name) == null) return null
        return try {
            val canonicalDir = dir.canonicalFile
            val canonicalFile = File(dir, name).canonicalFile
            if (canonicalFile != File(canonicalDir, name)) return null
            if (!canonicalFile.isFile) return null
            canonicalFile
        } catch (e: IOException) {
            null
        }
    }
}
