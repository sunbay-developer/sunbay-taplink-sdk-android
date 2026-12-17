package com.sunmi.tapro.taplink.communication.logstore

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import java.io.File
import java.io.IOException

/**
 * SDK 日志留存的进程级入口（SPEC-SDK-LOG-PULL-001）。
 *
 * - [attach] 由 Provider `onCreate` 与 `TaplinkSDK.init` 第一行调用，幂等，本身不做磁盘 IO；
 * - [submit] 由 `LogUtil` 的出口调用，在调用方线程只做对象创建与入队；
 * - 目录创建、扫描、清理、写入全部在 [SdkLogWriter] 的 daemon 线程完成。
 *
 * 本对象及其依赖不得调用 `LogUtil`，自身异常只经 `android.util.Log` 节流记录，避免递归。
 */
object SdkLogStore {

    private const val SELF_TAG = "TaplinkSdkLogStore"

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var retainer: SdkLogRetainer = newRetainer()

    /**
     * 接入存储（幂等）：记录 Application Context 并启动留存。不做磁盘 IO。
     *
     * @param context 任意 Context，内部取 applicationContext
     */
    @JvmStatic
    fun attach(context: Context) {
        try {
            if (appContext == null) {
                appContext = context.applicationContext ?: context
            }
            retainer.attach()
        } catch (t: Throwable) {
            // 留存是旁路能力：接入失败不得让 SDK init 或 Provider 创建失败；此处不能调用 LogUtil
            Log.w(SELF_TAG, "attach failed, retention disabled for this process", t)
        }
    }

    /**
     * 提交一条日志；在调用方线程只做对象创建与入队，永不抛出。
     *
     * @param priority 日志优先级（`android.util.Log` 数值）
     * @param tag 日志标签
     * @param message 日志内容（已含调用点前缀）
     */
    @JvmStatic
    fun submit(priority: Int, tag: String?, message: String?) {
        try {
            retainer.submit(
                SdkLogEntry(
                    timeMillis = System.currentTimeMillis(),
                    priority = priority,
                    pid = android.os.Process.myPid(),
                    tid = Thread.currentThread().id,
                    tag = tag ?: "",
                    message = message ?: "",
                )
            )
        } catch (t: Throwable) {
            // 留存是旁路能力，任何异常都不得影响调用方；此处无法再入留存，也不调用 LogUtil
        }
    }

    /**
     * 返回留存目录（`noBackupFilesDir/taplink_sdk_logs`），不创建。
     *
     * `getNoBackupFilesDir()` 首次调用会创建 noBackup 目录，只应在后台线程或 Provider 的 Binder 线程调用。
     * 它返回 null（JVM 单测环境或个别异常 ROM）时返回 null，绝不退化为相对路径（否则日志会写到进程当前目录）。
     *
     * @param context 任意 Context
     * @return 留存目录；noBackup 目录不可用时为 null
     */
    @JvmStatic
    fun logDir(context: Context): File? = context.noBackupFilesDir?.let { File(it, SdkLogNamePolicy.DIR_NAME) }

    /**
     * 写盘器使用的留存目录：不可用时抛 [IOException]，由写盘器按“写盘失败”降级并退避重试。
     *
     * @param context 任意 Context
     * @return 留存目录
     * @throws IOException noBackup 目录不可用
     */
    @JvmStatic
    @Throws(IOException::class)
    fun requireLogDir(context: Context): File = logDir(context) ?: throw IOException("noBackupFilesDir unavailable")

    /** 仅供测试：替换进程级留存器。不属于 SDK 公开 API，集成方不得调用。 */
    @VisibleForTesting
    @JvmStatic
    fun installRetainerForTest(replacement: SdkLogRetainer) {
        retainer = replacement
    }

    /** 创建默认留存器：写盘器在自有线程里解析目录与进程标签。 */
    private fun newRetainer(): SdkLogRetainer = SdkLogRetainer(writerFactory = {
        SdkLogWriter(
            dirProvider = { requireLogDir(requireNotNull(appContext) { "store not attached" }) },
            processTagProvider = { currentProcessTag() },
            reporter = { message, t -> Log.w(SELF_TAG, message, t) },
        )
    })

    /** 读取 `/proc/self/cmdline` 得到进程名并生成标签；失败视为默认进程。仅在写盘线程调用。 */
    private fun currentProcessTag(): String? {
        val context = appContext ?: return null
        val processName = try {
            File("/proc/self/cmdline").readText().trim { it == '\u0000' || it.isWhitespace() }
        } catch (t: Throwable) {
            null
        }
        return SdkLogNamePolicy.processTagOf(processName, context.packageName)
    }
}
