package com.sunmi.tapro.taplink.sdk.model.request.transaction

/**
 * Base Transaction Request
 *
 * Abstract base class for all transaction request classes, providing common validation interface
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
abstract class BaseTransactionRequest {

    @Transient private var routeTerminalSn: String? = null

    /** Local destination captured by the SDK; excluded from the business/signature payload. */
    internal val terminalSn: String? get() = routeTerminalSn

    internal fun bindTerminalSn(value: String?) { routeTerminalSn = value }

    internal fun <T : BaseTransactionRequest> copyRouteTo(target: T): T = target.also {
        it.bindTerminalSn(terminalSn)
    }

    /**
     * Validate request parameters
     *
     * @return ValidationResult containing validation status and error list
     */
    abstract fun validate(): ValidationResult
}
