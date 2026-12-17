package com.sunmi.tapro.taplink.communication.logstore

import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

/**
 * 留存入口：负责“接入前预缓冲、接入后转交写盘器”的切换（R4）。
 *
 * - 接入（[attach]）前产生的 i/w/e 日志进入有界预缓冲（≤ 500 条且 ≤ 1MB），溢出丢弃最旧并计数；
 * - [attach] 幂等：持锁创建写盘器并先把预缓冲按序转入其队列，再发布写盘器，
 *   这样回放日志必然排在回放期间到达的新日志之前；
 * - 从未接入则不留存。
 *
 * 本类不做磁盘 IO；磁盘 IO 全部在 [SdkLogWriter] 的 daemon 线程完成。
 *
 * @property writerFactory 创建写盘器的工厂，仅在首次 [attach] 时调用
 * @property preBufferMaxEntries 预缓冲条数上限
 * @property preBufferMaxBytes 预缓冲字节上限
 */
class SdkLogRetainer(
    private val writerFactory: () -> SdkLogWriter,
    private val preBufferMaxEntries: Int = 500,
    private val preBufferMaxBytes: Int = 1024 * 1024,
) {

    private val lock = Any()
    private val preBuffer = ArrayDeque<SdkLogEntry>()
    private var preBufferBytes = 0

    @Volatile
    private var writer: SdkLogWriter? = null

    /** 预缓冲溢出被丢弃的条数，仅供测试读取。 */
    val preBufferDropped = AtomicLong(0)

    /** 是否已接入，仅供测试读取。 */
    val isAttached: Boolean get() = writer != null

    /** 接入后的写盘器，未接入为 null，仅供测试读取。 */
    val currentWriter: SdkLogWriter? get() = writer

    /**
     * 提交一条日志：已接入则直接入写盘队列；未接入则进入预缓冲。非阻塞、无磁盘 IO。
     *
     * @param entry 日志条目
     */
    fun submit(entry: SdkLogEntry) {
        val w = writer
        if (w != null) {
            w.submit(entry)
            return
        }
        synchronized(lock) {
            val published = writer
            if (published != null) {
                published.submit(entry)
                return
            }
            addToPreBuffer(entry)
        }
    }

    /**
     * 接入存储（幂等）。首次调用创建写盘器并回放预缓冲；重复调用无副作用。
     *
     * @return 本次调用完成了接入为 true；此前已接入为 false
     */
    fun attach(): Boolean {
        if (writer != null) return false
        synchronized(lock) {
            if (writer != null) return false
            val created = writerFactory()
            while (preBuffer.isNotEmpty()) {
                created.submit(preBuffer.pollFirst()!!)
            }
            preBufferBytes = 0
            writer = created
            return true
        }
    }

    /** 加入预缓冲；超过条数或字节上限时从最旧开始丢弃并计数。调用方须持有 [lock]。 */
    private fun addToPreBuffer(entry: SdkLogEntry) {
        preBuffer.addLast(entry)
        preBufferBytes += entry.approxBytes
        while (preBuffer.size > preBufferMaxEntries || preBufferBytes > preBufferMaxBytes) {
            val dropped = preBuffer.pollFirst() ?: break
            preBufferBytes -= dropped.approxBytes
            preBufferDropped.incrementAndGet()
        }
    }
}
