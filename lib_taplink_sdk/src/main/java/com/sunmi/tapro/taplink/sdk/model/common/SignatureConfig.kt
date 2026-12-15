package com.sunmi.tapro.taplink.sdk.model.common

import com.sunmi.tapro.taplink.sdk.enums.SignatureEntryLocation
import java.math.BigDecimal

/**
 * Per-transaction signature settings managed by the POS.
 *
 * The configuration source is selected as a whole through [useHostConfig]; the host signature
 * configuration and the request signature configuration are never merged field by field.
 *
 * For backwards compatibility with the pre-1.0.8 `signatureEntryLocation` field, providing an
 * [entryLocation] is by itself enough to select the request configuration — see
 * [resolvedUseHostConfig].
 *
 * Amounts use the transaction currency's smallest unit.
 *
 * This is a regular class (not a data class) so that [allowSkip] can be set through
 * [setAllowSkip] without changing the published constructor, `copy` and `componentN` signatures.
 */
class SignatureConfig(
    /**
     * Whether the whole signature configuration comes from the Tapro host (default: true).
     * - true: the host signature configuration is used and [entryLocation]/[threshold] are ignored
     * - false: the request configuration is used and the host configuration is never read;
     *   [entryLocation] must then be provided explicitly (use [SignatureEntryLocation.NONE]
     *   to explicitly disable signature capture)
     */
    val useHostConfig: Boolean = true,
    /**
     * Where the signature is captured for this transaction.
     *
     * Required when the request configuration is used. [SignatureEntryLocation.NONE] explicitly
     * disables signature capture and cannot be combined with a [threshold].
     */
    val entryLocation: SignatureEntryLocation? = null,
    /**
     * Amount above which a signature is captured, in the smallest currency unit (cents).
     *
     * The comparison is **strictly greater than**: with `threshold = 5000` ($50.00) a $50.00
     * transaction captures **no** signature, while $50.01 does. `null` (the default) captures a
     * signature for every amount.
     *
     * Must be a non-negative integer, and must be `null` when [entryLocation] is
     * [SignatureEntryLocation.NONE].
     */
    val threshold: BigDecimal? = null,
) {
    /**
     * The configuration source actually applied to the transaction.
     *
     * An explicitly provided [entryLocation] always wins over [useHostConfig], so
     * `SignatureConfig(entryLocation = ON_SCREEN)` keeps the pre-1.0.8
     * `signatureEntryLocation` behaviour (override the host configuration for this
     * transaction) instead of being silently ignored because [useHostConfig] defaults to true.
     */
    val resolvedUseHostConfig: Boolean
        get() = useHostConfig && entryLocation == null

    /**
     * Whether the cardholder may skip the Tapro on-screen signature page (default: null).
     *
     * - null: not set; Tapro keeps its current behaviour and shows the **Skip** button
     * - true: the **Skip** button is shown
     * - false: the **Skip** button is hidden and the back key is blocked on the signature page,
     *   so the cardholder must sign to continue
     *
     * It only controls the Skip button. It never changes whether a signature is captured, where,
     * or above which amount — that is still decided by [useHostConfig], [entryLocation] and
     * [threshold] (or the host configuration). When no on-screen signature page is shown the
     * value has no effect. It applies the same way whether the configuration comes from the host
     * or from the request.
     *
     * Effective from Tapro 1.0.6. Earlier Tapro versions ignore it; the SDK does not check the
     * Tapro version.
     *
     * With `false`, a cardholder who cannot or will not sign keeps the terminal on the signature
     * page: ABORT is rejected at that stage and restarting the terminal is the only way out, with
     * no guarantee about the transaction state afterwards. A SAF (offline) sale left unsigned is
     * discarded on restart and is not forwarded. If the request times out (306), call `query()`
     * before deciding anything; never resend. When retrying after 307/308 with a new
     * `transactionRequestId`, set this value again. Tapro treats any JSON value other than
     * `true`/`false` as not set.
     */
    var allowSkip: Boolean? = null
        private set

    /**
     * Sets [allowSkip] and returns this instance for chaining (Kotlin and Java alike).
     */
    fun setAllowSkip(allowSkip: Boolean?): SignatureConfig = apply {
        this.allowSkip = allowSkip
    }

    /**
     * Copies the three constructor fields with the published signature; [allowSkip] is kept.
     */
    fun copy(
        useHostConfig: Boolean = this.useHostConfig,
        entryLocation: SignatureEntryLocation? = this.entryLocation,
        threshold: BigDecimal? = this.threshold,
    ): SignatureConfig = SignatureConfig(useHostConfig, entryLocation, threshold).also {
        it.allowSkip = allowSkip
    }

    operator fun component1(): Boolean = useHostConfig

    operator fun component2(): SignatureEntryLocation? = entryLocation

    operator fun component3(): BigDecimal? = threshold

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SignatureConfig) return false
        return useHostConfig == other.useHostConfig &&
            entryLocation == other.entryLocation &&
            threshold == other.threshold &&
            allowSkip == other.allowSkip
    }

    /** Matches the former data-class hash when [allowSkip] is null. */
    override fun hashCode(): Int {
        var result = useHostConfig.hashCode()
        result = 31 * result + (entryLocation?.hashCode() ?: 0)
        result = 31 * result + (threshold?.hashCode() ?: 0)
        allowSkip?.let { result = 31 * result + it.hashCode() }
        return result
    }

    /** Matches the former data-class text when [allowSkip] is null. */
    override fun toString(): String {
        val skip = allowSkip?.let { ", allowSkip=$it" }.orEmpty()
        return "SignatureConfig(useHostConfig=$useHostConfig, entryLocation=$entryLocation, threshold=$threshold$skip)"
    }

    companion object {
        /**
         * Uses the host signature configuration as a whole.
         */
        @JvmStatic
        fun useHostConfig(): SignatureConfig = SignatureConfig(useHostConfig = true)

        @JvmStatic
        fun onScreen(): SignatureConfig =
            SignatureConfig(useHostConfig = false, entryLocation = SignatureEntryLocation.ON_SCREEN)

        @JvmStatic
        fun onScreenAbove(threshold: BigDecimal): SignatureConfig =
            SignatureConfig(false, SignatureEntryLocation.ON_SCREEN, threshold)

        @JvmStatic
        fun onReceipt(): SignatureConfig =
            SignatureConfig(useHostConfig = false, entryLocation = SignatureEntryLocation.ON_RECEIPT)

        @JvmStatic
        fun onReceiptAbove(threshold: BigDecimal): SignatureConfig =
            SignatureConfig(false, SignatureEntryLocation.ON_RECEIPT, threshold)

        @JvmStatic
        fun none(): SignatureConfig =
            SignatureConfig(useHostConfig = false, entryLocation = SignatureEntryLocation.NONE)
    }
}
