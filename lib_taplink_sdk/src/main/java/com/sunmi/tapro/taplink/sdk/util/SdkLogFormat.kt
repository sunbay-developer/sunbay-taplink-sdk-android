package com.sunmi.tapro.taplink.sdk.util

import com.sunmi.tapro.taplink.communication.logstore.SdkLogRedactor
import com.sunmi.tapro.taplink.sdk.model.TerminalConnectionEvent
import com.sunmi.tapro.taplink.sdk.model.common.PaymentEvent
import com.sunmi.tapro.taplink.sdk.model.request.PaymentRequest
import com.sunmi.tapro.taplink.sdk.model.response.PaymentResult

/**
 * 关键日志的统一格式（SPEC-SDK-LOG-PULL-001 v1.2 R14、R20）。
 *
 * - 摘要只取白名单字段（交易标识、金额与币种、状态码、事件码），不拼接请求/结果对象本身：
 *   `PaymentResult.toString()` 含卡信息与小票，`TaplinkConfig.toString()` 含 secretKey；
 * - 原始报文一律经 [SdkLogRedactor.forLog] 遮蔽并截断后输出；
 * - 交易相关行以 `[TAPLINK-TX] traceId=<traceId>` 开头，连接事件以 `[TAPLINK-CONN]` 开头，便于按单检索。
 */
internal object SdkLogFormat {

    private const val NONE = "-"

    /**
     * 交易日志前缀。
     *
     * @param traceId 本笔交易的 traceId；缺失时为 `-`
     * @return `[TAPLINK-TX] traceId=<traceId>`
     */
    fun tx(traceId: String?): String = "[TAPLINK-TX] traceId=${traceId ?: NONE}"

    /**
     * 交易发送摘要。
     *
     * @param request 交易请求
     * @param traceId 本笔帧的 traceId
     * @param timeoutMillis 本笔实际使用的超时（毫秒）
     * @return 摘要行
     */
    fun request(request: PaymentRequest, traceId: String, timeoutMillis: Long): String {
        val amount = request.amount
        return "${tx(traceId)} | send action=${request.action}, " +
            "transactionRequestId=${request.transactionRequestId ?: NONE}, " +
            "referenceOrderId=${request.referenceOrderId ?: NONE}, " +
            "originalTransactionRequestId=${request.originalTransactionRequestId ?: NONE}, " +
            "amount=${amount?.orderAmount?.toPlainString() ?: NONE} ${amount?.pricingCurrency ?: NONE}, " +
            "tip=${(request.tipAmount ?: amount?.tipAmount)?.toPlainString() ?: NONE}, " +
            "safMode=${request.safMode ?: NONE}, timeoutMs=$timeoutMillis"
    }

    /**
     * 遮蔽后的原始请求报文行。
     *
     * @param traceId 本笔帧的 traceId
     * @param frameJson 将要发送的完整帧 JSON
     * @return 日志行
     */
    fun requestFrame(traceId: String?, frameJson: String?): String =
        "${tx(traceId)} | request frame: ${SdkLogRedactor.forLog(frameJson)}"

    /**
     * 遮蔽后的原始响应报文行。
     *
     * @param traceId 帧中的 traceId
     * @param frameJson 收到的完整帧 JSON
     * @return 日志行
     */
    fun responseFrame(traceId: String?, frameJson: String?): String =
        "${tx(traceId)} | response frame: ${SdkLogRedactor.forLog(frameJson)}"

    /**
     * 交易终态摘要（即将分发 onSuccess）。
     *
     * @param event 终态事件名，如 COMPLETED、CANCEL
     * @param result 解析后的结果
     * @return 摘要行
     */
    fun result(event: String, result: PaymentResult): String {
        val amount = result.amount
        return "${tx(result.traceId)} | $event -> onSuccess: code=${result.code}, " +
            "transactionStatus=${result.transactionStatus ?: NONE}, " +
            "transactionType=${result.transactionType ?: NONE}, " +
            "transactionResultCode=${result.transactionResultCode ?: NONE}, " +
            "transactionRequestId=${result.transactionRequestId ?: NONE}, " +
            "referenceOrderId=${result.referenceOrderId ?: NONE}, " +
            "amount=${amount?.transAmount?.toPlainString() ?: NONE} ${amount?.priceCurrency ?: NONE}"
    }

    /**
     * 进度事件摘要（即将分发 onProgress）。
     *
     * @param traceId 帧中的 traceId
     * @param event 进度事件
     * @return 摘要行
     */
    fun progress(traceId: String?, event: PaymentEvent): String =
        "${tx(traceId)} | progress -> onProgress: eventCode=${event.eventCode}, progress=${event.progress}"

    /**
     * 失败摘要（即将分发 onFailure）。
     *
     * @param traceId 本笔 traceId
     * @param code 错误码
     * @param message 错误文案
     * @return 摘要行
     */
    fun failure(traceId: String?, code: String, message: String?): String =
        "${tx(traceId)} | -> onFailure: code=$code, message=${message ?: NONE}"

    /**
     * 终端连接事件摘要。
     *
     * @param event 终端连接事件
     * @return 摘要行
     */
    fun connectionEvent(event: TerminalConnectionEvent): String =
        "[TAPLINK-CONN] event type=${event.type}, code=${event.code ?: NONE}, " +
            "operationId=${event.operationId}, terminalSn=${event.terminalSn ?: NONE}, " +
            "taproVersion=${event.taproVersion ?: NONE}, recovery=${event.recovery ?: NONE}, " +
            "originalTraceId=${event.originalTraceId ?: NONE}, reason=${event.reason ?: NONE}"
}
