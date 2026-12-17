package com.sunmi.tapro.taplink.communication.logstore

import android.content.ContentProvider
import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * 向 Tapro 暴露 SDK 本地留存日志的只读 ContentProvider（SPEC-SDK-LOG-PULL-001 R8–R13，契约见 spec §3）。
 *
 * - authority：`<applicationId>.taplink.sdklog`（由 manifest 的 `${applicationId}` 占位符生成）；
 * - 只支持“列出”与“按名称只读打开”，其余入口先校验调用方，再抛 [UnsupportedOperationException]；
 * - 每个覆写入口首行调用 [enforceCaller]，不依赖框架默认实现“碰巧”委托；
 * - 唯一不校验调用方的入口是 [getType]（返回 null）与保持框架默认拒绝的 `checkUriPermission`（R9 例外）；
 * - `onCreate` 在主线程且早于 `Application.onCreate`，因此只接入存储，不做任何磁盘 IO（R4）。
 */
class SdkLogProvider : ContentProvider() {

    /** 调用方校验；`internal var` 仅供 androidTest 注入伪造的调用方（直调时 callingPackage 恒为 null）。 */
    internal var guard = SdkLogCallerGuard({ callingPackage })

    /** 接入留存存储；零磁盘 IO。 */
    override fun onCreate(): Boolean {
        context?.let { SdkLogStore.attach(it) }
        return true
    }

    /** 校验调用方，不被允许时抛 [SecurityException]。 */
    private fun enforceCaller() = guard.enforce()

    // ---------- 允许的两项能力 ----------

    /** 列出留存文件（仅 `content://<authority>/files`）；忽略 projection、selection、sortOrder。 */
    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        enforceCaller()
        val cursor = MatrixCursor(COLUMNS)
        if (uri.pathSegments != listOf(PATH_FILES)) return cursor
        val dir = SdkLogStore.logDir(requireNotNull(context)) ?: return cursor
        for (info in listFiles(dir)) {
            cursor.addRow(arrayOf<Any>(info.name, info.day, info.size, info.lastModified))
        }
        return cursor
    }

    /** Bundle 重载：先校验，再委托 5 参版，防止日后只覆写本重载而漏校验。 */
    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        queryArgs: Bundle?,
        cancellationSignal: CancellationSignal?,
    ): Cursor {
        enforceCaller()
        return query(uri, projection, null, null, null)
    }

    /** 只读打开单个留存文件；mode 必须精确等于 `"r"`。 */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        enforceCaller()
        if (mode != "r") throw SecurityException("SDK logs are read-only")
        val name = SdkLogNamePolicy.nameFromSegments(uri.pathSegments) ?: throw FileNotFoundException("no such log")
        val dir = SdkLogStore.logDir(requireNotNull(context)) ?: throw FileNotFoundException("no such log")
        val file = SdkLogNamePolicy.resolveSafely(dir, name) ?: throw FileNotFoundException("no such log")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** 带取消信号的重载：先校验，再委托。 */
    override fun openFile(uri: Uri, mode: String, signal: CancellationSignal?): ParcelFileDescriptor? {
        enforceCaller()
        return openFile(uri, mode)
    }

    /** 资源文件重载：先校验，再委托 [openFile]。 */
    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        enforceCaller()
        val pfd = openFile(uri, mode) ?: return null
        return AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    /** 资源文件带取消信号重载：先校验，再委托。 */
    override fun openAssetFile(uri: Uri, mode: String, signal: CancellationSignal?): AssetFileDescriptor? {
        enforceCaller()
        return openAssetFile(uri, mode)
    }

    /** 类型化资源文件：先校验，再按只读委托。 */
    override fun openTypedAssetFile(uri: Uri, mimeTypeFilter: String, opts: Bundle?): AssetFileDescriptor? {
        enforceCaller()
        return openAssetFile(uri, "r")
    }

    /** 类型化资源文件带取消信号重载：先校验，再按只读委托。 */
    override fun openTypedAssetFile(
        uri: Uri,
        mimeTypeFilter: String,
        opts: Bundle?,
        signal: CancellationSignal?,
    ): AssetFileDescriptor? {
        enforceCaller()
        return openAssetFile(uri, "r")
    }

    /** R9 例外：不校验调用方，固定返回 null，不泄漏信息。 */
    override fun getType(uri: Uri): String? = null

    /** 先校验调用方，再返回 null。 */
    override fun getStreamTypes(uri: Uri, mimeTypeFilter: String): Array<String>? {
        enforceCaller()
        return null
    }

    // ---------- 其余入口：先校验，再拒绝 ----------

    override fun insert(uri: Uri, values: ContentValues?): Uri? = rejectAfterEnforce()

    override fun bulkInsert(uri: Uri, values: Array<out ContentValues>): Int = rejectAfterEnforce()

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        rejectAfterEnforce()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = rejectAfterEnforce()

    override fun applyBatch(
        authority: String,
        operations: ArrayList<ContentProviderOperation>,
    ): Array<ContentProviderResult> = rejectAfterEnforce()

    override fun applyBatch(operations: ArrayList<ContentProviderOperation>): Array<ContentProviderResult> =
        rejectAfterEnforce()

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = rejectAfterEnforce()

    override fun call(authority: String, method: String, arg: String?, extras: Bundle?): Bundle? = rejectAfterEnforce()

    override fun refresh(uri: Uri?, extras: Bundle?, cancellationSignal: CancellationSignal?): Boolean =
        rejectAfterEnforce()

    override fun canonicalize(url: Uri): Uri? = rejectAfterEnforce()

    override fun uncanonicalize(url: Uri): Uri? = rejectAfterEnforce()

    /** 先校验调用方（非 Tapro 得 SecurityException），再对不支持的入口抛 [UnsupportedOperationException]。 */
    private fun <T> rejectAfterEnforce(): T {
        enforceCaller()
        throw UnsupportedOperationException("SDK log provider is read-only")
    }

    /** 扫描留存目录：只收录匹配白名单、经安全解析的普通文件，按日期、序号数值序升序。 */
    private fun listFiles(dir: File): List<SdkLogFileInfo> {
        val names = dir.list() ?: return emptyList()
        val result = ArrayList<SdkLogFileInfo>()
        for (name in names) {
            val parsed = SdkLogNamePolicy.parse(name) ?: continue
            val file = SdkLogNamePolicy.resolveSafely(dir, name) ?: continue
            result.add(SdkLogFileInfo(name, parsed.day, parsed.seq, parsed.processTag, file.length(), file.lastModified()))
        }
        return result.sortedWith(compareBy<SdkLogFileInfo>({ it.day }, { it.seq }, { it.processTag ?: "" }))
    }

    private companion object {
        const val PATH_FILES = "files"
        val COLUMNS = arrayOf("name", "date", "size", "last_modified")
    }
}
