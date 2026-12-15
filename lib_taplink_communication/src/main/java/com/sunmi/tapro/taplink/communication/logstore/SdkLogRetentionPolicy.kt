package com.sunmi.tapro.taplink.communication.logstore

/** 留存文件的元信息（由目录扫描得到）。 */
data class SdkLogFileInfo(
    val name: String,
    val day: String,
    val seq: Int,
    val processTag: String?,
    val size: Long,
    val lastModified: Long,
)

/** 写入目标：留存日期、序号与文件名。 */
data class SdkLogTarget(val day: String, val seq: Int, val name: String)

/**
 * 留存容量与保留参数（R6，数值为共同契约自注的 AI 估计值）。
 *
 * @property maxFileBytes 单文件上限，默认 2MB
 * @property maxTotalBytes 每个集成方总量上限，默认 20MB
 * @property retentionDays 保留天数（今天算第 1 天），默认 7
 * @property activeGraceMillis 判定“有进程仍在写”的最近修改窗口，默认 60 秒
 */
data class SdkLogLimits(
    val maxFileBytes: Long = 2L * 1024 * 1024,
    val maxTotalBytes: Long = 20L * 1024 * 1024,
    val retentionDays: Int = 7,
    val activeGraceMillis: Long = 60_000L,
)

/**
 * 留存滚动与淘汰的纯逻辑（R6、R7⑤）。
 *
 * 不触碰文件系统：输入为目录扫描结果，输出为写入目标与待删除文件名，便于 JVM 单测。
 */
object SdkLogRetentionPolicy {

    /**
     * 选择下一行日志的写入目标。
     *
     * 在“今天且同进程标签”的文件中取序号最大者；若不存在则新建序号 1；
     * 若写入后会超过单文件上限（写入前判定）则滚动到下一序号；序号用尽返回 null（当日停止新增留存）。
     *
     * @param files 目录中现有的留存文件
     * @param today 今天的留存日期
     * @param processTag 本进程标签（默认进程为 null）
     * @param lineBytes 待写入行的字节数
     * @param limits 容量参数
     * @return 写入目标；序号用尽时为 null
     */
    @JvmStatic
    fun pickTarget(
        files: List<SdkLogFileInfo>,
        today: String,
        processTag: String?,
        lineBytes: Int,
        limits: SdkLogLimits,
    ): SdkLogTarget? {
        val latest = files
            .filter { it.day == today && it.processTag == processTag }
            .maxByOrNull { it.seq }
        val seq = when {
            latest == null -> 1
            latest.size + lineBytes > limits.maxFileBytes -> latest.seq + 1
            else -> latest.seq
        }
        if (seq > SdkLogNamePolicy.MAX_SEQ) return null
        return SdkLogTarget(today, seq, SdkLogNamePolicy.build(today, seq, processTag))
    }

    /**
     * 计算需要删除的文件名。
     *
     * 规则：①早于保留期的文件一律删除；②其余文件按（日期、序号数值序）从最旧开始淘汰，
     * 直到“既有总量 + 一个单文件上限 ≤ 总量上限”，使含在写文件的总量不超过上限；
     * 淘汰跳过正在写的文件（[activeName]）与最近 [SdkLogLimits.activeGraceMillis] 内被**其他进程**（标签不同）修改过的文件；
     * 本进程自己刚滚动完的文件不受该保护窗约束，可被淘汰。
     *
     * @param files 目录中现有的留存文件
     * @param nowMillis 当前时间
     * @param earliestKeptDay 最早保留日期（见 [SdkLogDates.earliestKeptDay]）
     * @param activeName 本进程当前正在写的文件名；无则为 null
     * @param ownProcessTag 本进程标签（默认进程为 null）
     * @param limits 容量参数
     * @return 待删除的文件名列表
     */
    @JvmStatic
    fun selectEvictions(
        files: List<SdkLogFileInfo>,
        nowMillis: Long,
        earliestKeptDay: String,
        activeName: String?,
        ownProcessTag: String?,
        limits: SdkLogLimits,
    ): List<String> {
        val expired = files.filter { it.day < earliestKeptDay }
        val survivors = files.filter { it.day >= earliestKeptDay }
            .sortedWith(compareBy<SdkLogFileInfo>({ it.day }, { it.seq }, { it.processTag ?: "" }))
        var total = survivors.sumOf { it.size }
        val evicted = ArrayList<String>(expired.map { it.name })
        for (file in survivors) {
            if (total + limits.maxFileBytes <= limits.maxTotalBytes) break
            if (file.name == activeName) continue
            if (file.processTag != ownProcessTag && nowMillis - file.lastModified < limits.activeGraceMillis) continue
            evicted.add(file.name)
            total -= file.size
        }
        return evicted
    }
}
