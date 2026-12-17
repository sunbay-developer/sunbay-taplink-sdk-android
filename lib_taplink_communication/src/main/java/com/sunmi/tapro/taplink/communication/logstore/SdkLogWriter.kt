package com.sunmi.tapro.taplink.communication.logstore

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * SDK 日志写盘器（R5、R6、R7）。
 *
 * - 调用方线程只调用 [submit] 入队，绝不阻塞、不做磁盘 IO；队列有界，满时丢弃新日志并递增 [droppedCount]。
 * - 所有磁盘 IO（建目录、扫描、清理、追加写、flush）都在自有的 daemon 线程完成。
 * - 写盘失败不崩溃、不向调用方抛异常，线程捕获 Throwable 后自愈；自身异常只经 [reporter] 节流报告（≤1 次/分钟），
 *   本类不得使用 `LogUtil`，避免递归入队。
 *
 * @property dirProvider 返回留存目录；在写盘线程调用（含 `getNoBackupFilesDir()` 这类可能触盘的取值）
 * @property processTagProvider 返回本进程标签（默认进程为 null）；在写盘线程调用一次并缓存
 * @property limits 容量参数
 * @property clock 当前时间来源，可注入以便测试
 * @property timeZoneProvider 设备本地时区来源
 * @property reporter 自身异常的节流报告出口
 * @property queueMaxEntries 队列条数上限
 * @property queueMaxBytes 队列字节上限
 * @property flushIntervalMs 批量 flush 的时间间隔
 * @property flushBatch 批量 flush 的条数阈值
 * @property retryBackoffMs 写盘失败或序号用尽后的退避时间，期间到达的日志直接丢弃（计数），避免反复扫描目录放大 IO
 * @property existCheckIntervalMs 检查当前文件是否仍存在的最小间隔；文件或目录被外部删除后，最多这么久内的日志
 *   会写进已删除的文件，之后自动重建目录与文件
 */
class SdkLogWriter(
    private val dirProvider: () -> File,
    private val processTagProvider: () -> String? = { null },
    private val limits: SdkLogLimits = SdkLogLimits(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() },
    private val reporter: (String, Throwable?) -> Unit = { _, _ -> },
    private val queueMaxEntries: Int = 2000,
    private val queueMaxBytes: Int = 4 * 1024 * 1024,
    private val flushIntervalMs: Long = 1000L,
    private val flushBatch: Int = 50,
    private val retryBackoffMs: Long = 2000L,
    private val existCheckIntervalMs: Long = 1000L,
) {

    /** 队列元素：日志或 flush 屏障。 */
    private sealed class Item {
        class Log(val entry: SdkLogEntry) : Item()
        class Barrier(val latch: CountDownLatch) : Item()
    }

    private val queue = LinkedBlockingQueue<Item>()
    private val queuedBytes = AtomicInteger(0)
    private val queuedEntries = AtomicInteger(0)
    private val started = AtomicInteger(0)

    /** 被丢弃的日志条数（队列满或写盘失败），仅供测试与节流报告读取。 */
    val droppedCount = AtomicLong(0)

    /** 写盘失败次数，仅供测试读取。 */
    val failureCount = AtomicLong(0)

    @Volatile
    private var lastReportMillis = Long.MIN_VALUE

    // 以下状态只在写盘线程访问
    private var stream: BufferedOutputStream? = null
    private var currentName: String? = null
    private var currentFile: File? = null
    private var lastExistCheckMillis = 0L
    private var currentDay: String? = null
    private var currentSize: Long = 0
    private var pendingSinceFlush = 0
    private var lastFlushMillis = 0L
    private var retryNotBeforeMillis = Long.MIN_VALUE
    private var processTag: String? = null
    private var processTagLoaded = false

    /**
     * 提交一条日志；非阻塞。
     *
     * @param entry 日志条目
     * @return 入队成功为 true；队列满被丢弃为 false
     */
    fun submit(entry: SdkLogEntry): Boolean {
        val bytes = entry.approxBytes
        if (queuedEntries.get() >= queueMaxEntries || queuedBytes.get() + bytes > queueMaxBytes) {
            droppedCount.incrementAndGet()
            return false
        }
        queuedEntries.incrementAndGet()
        queuedBytes.addAndGet(bytes)
        queue.offer(Item.Log(entry))
        ensureStarted()
        return true
    }

    /**
     * 等待此前提交的日志全部处理并 flush（仅用于测试与关闭前排空）。
     *
     * @param timeoutMs 最长等待毫秒数
     * @return 在超时前完成为 true
     */
    fun drainAndFlush(timeoutMs: Long): Boolean {
        ensureStarted()
        val latch = CountDownLatch(1)
        queue.offer(Item.Barrier(latch))
        return latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    }

    /** 首次提交时惰性启动 daemon 写盘线程（线程创建不属于磁盘 IO）。 */
    private fun ensureStarted() {
        if (started.compareAndSet(0, 1)) {
            val thread = Thread({ runLoop() }, "taplink-sdk-log-writer")
            thread.isDaemon = true
            thread.priority = Thread.MIN_PRIORITY
            thread.start()
        }
    }

    /** 写盘线程主循环：取日志写入，空闲或到期时 flush；任何异常都不终止线程。 */
    private fun runLoop() {
        while (true) {
            try {
                val item = queue.poll(flushIntervalMs, TimeUnit.MILLISECONDS)
                if (item == null) {
                    flushQuietly()
                    continue
                }
                when (item) {
                    is Item.Log -> {
                        queuedEntries.decrementAndGet()
                        queuedBytes.addAndGet(-item.entry.approxBytes)
                        handle(item.entry)
                    }
                    is Item.Barrier -> {
                        flushQuietly()
                        item.latch.countDown()
                    }
                }
            } catch (t: Throwable) {
                failureCount.incrementAndGet()
                report("log writer loop error", t)
            }
        }
    }

    /** 处理一条日志：必要时滚动，追加写，按策略 flush；失败时丢弃该条并重置流以便下次重试。 */
    private fun handle(entry: SdkLogEntry) {
        if (stream == null && clock() < retryNotBeforeMillis) {
            // 退避期内：上一次打开/写入失败，不再重复扫描目录
            droppedCount.incrementAndGet()
            return
        }
        try {
            reopenIfFileRemoved()
            val line = SdkLogFormatter.format(entry, timeZoneProvider())
            val bytes = line.toByteArray(Charsets.UTF_8)
            val day = SdkLogDates.dayOf(entry.timeMillis, timeZoneProvider())
            val out = ensureStream(day, bytes.size) ?: run {
                droppedCount.incrementAndGet()
                retryNotBeforeMillis = clock() + retryBackoffMs
                return
            }
            out.write(bytes)
            currentSize += bytes.size
            pendingSinceFlush++
            val now = clock()
            if (entry.priority >= ERROR_PRIORITY || pendingSinceFlush >= flushBatch || now - lastFlushMillis >= flushIntervalMs) {
                flushQuietly()
            }
        } catch (t: Throwable) {
            droppedCount.incrementAndGet()
            failureCount.incrementAndGet()
            closeQuietly()
            retryNotBeforeMillis = clock() + retryBackoffMs
            report("write failed, entry dropped", t)
        }
    }

    /** 确保存在可写的当日文件；日期变化或写入将超过单文件上限时滚动并清理。 */
    private fun ensureStream(day: String, lineBytes: Int): BufferedOutputStream? {
        val existing = stream
        if (existing != null && currentDay == day && currentSize + lineBytes <= limits.maxFileBytes) {
            return existing
        }
        closeQuietly()
        val dir = dirProvider()
        if (!dir.exists() && !dir.mkdirs() && !dir.exists()) throw IOException("cannot create log dir")
        if (!processTagLoaded) {
            processTag = processTagProvider()
            processTagLoaded = true
        }
        val files = scan(dir)
        val now = clock()
        val earliest = SdkLogDates.earliestKeptDay(now, timeZoneProvider(), limits.retentionDays)
        // 先按“当日目标”选定活跃文件，再清理，保证清理不会误删即将写入的文件
        val target = SdkLogRetentionPolicy.pickTarget(files, day, processTag, lineBytes, limits) ?: return null
        for (name in SdkLogRetentionPolicy.selectEvictions(files, now, earliest, target.name, processTag, limits)) {
            File(dir, name).delete()
        }
        val file = File(dir, target.name)
        val size = if (file.exists()) file.length() else 0L
        val out = BufferedOutputStream(FileOutputStream(file, true), 8192)
        stream = out
        lastFlushMillis = clock()
        lastExistCheckMillis = lastFlushMillis
        currentFile = file
        currentName = target.name
        currentDay = day
        currentSize = size
        return out
    }

    /**
     * 当前文件被外部删除（单删文件或整个目录被删）时关闭旧流，下一次写入经 [ensureStream] 重建目录与文件。
     *
     * 打开的文件描述符在文件被删除后仍可写，但写入的是已脱离目录的 inode，日志对 Provider 不可见；
     * 若不检查，要等换日或滚动才会重新打开。按 [existCheckIntervalMs] 节流，每次只是一次 stat，且在写盘线程执行。
     */
    private fun reopenIfFileRemoved() {
        val file = currentFile ?: return
        if (stream == null) return
        val now = clock()
        if (now - lastExistCheckMillis < existCheckIntervalMs) return
        lastExistCheckMillis = now
        if (!file.exists()) {
            closeQuietly()
            report("log file removed externally, recreating: ${file.name}", null)
        }
    }

    /** 扫描留存目录，只收录文件名匹配白名单的普通文件。 */
    private fun scan(dir: File): List<SdkLogFileInfo> {
        val list = dir.listFiles() ?: return emptyList()
        val result = ArrayList<SdkLogFileInfo>()
        for (f in list) {
            val parsed = SdkLogNamePolicy.parse(f.name) ?: continue
            if (!f.isFile) continue
            result.add(SdkLogFileInfo(f.name, parsed.day, parsed.seq, parsed.processTag, f.length(), f.lastModified()))
        }
        return result
    }

    /** flush 当前流；失败时重置流并计入失败，不抛出。 */
    private fun flushQuietly() {
        try {
            stream?.flush()
        } catch (t: Throwable) {
            failureCount.incrementAndGet()
            closeQuietly()
            report("flush failed", t)
        }
        pendingSinceFlush = 0
        lastFlushMillis = clock()
    }

    /** 关闭当前流并清空状态，下次写入时重新选择目标文件。 */
    private fun closeQuietly() {
        try {
            stream?.close()
        } catch (ignored: Throwable) {
            // 关闭失败无补救动作；状态重置后下次写入会重新打开
        }
        stream = null
        currentFile = null
        currentName = null
        currentDay = null
        currentSize = 0
    }

    /** 节流（≤1 次/分钟）报告自身异常，并带上累计丢弃计数。 */
    private fun report(message: String, t: Throwable?) {
        val now = clock()
        if (lastReportMillis != Long.MIN_VALUE && now - lastReportMillis < REPORT_INTERVAL_MS) return
        lastReportMillis = now
        try {
            reporter("$message (dropped=${droppedCount.get()}, failures=${failureCount.get()})", t)
        } catch (ignored: Throwable) {
            // 报告出口自身异常不得影响写盘线程
        }
    }

    private companion object {
        const val ERROR_PRIORITY = 6
        const val REPORT_INTERVAL_MS = 60_000L
    }
}
