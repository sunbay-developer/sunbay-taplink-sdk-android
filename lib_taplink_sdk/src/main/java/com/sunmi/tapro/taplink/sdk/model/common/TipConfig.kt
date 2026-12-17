package com.sunmi.tapro.taplink.sdk.model.common

import com.sunmi.tapro.taplink.sdk.enums.TipMode

/**
 * Tip configuration class.
 *
 * Defines the on-screen tip behavior and suggestion options for a transaction.
 * A Sale may carry [allowTipAdjustment] alone alongside an existing `tipAmount`.
 * Collection settings remain mutually exclusive with an existing tip.
 *
 * The collection source is selected as a whole through [useHostConfig]; the host tip
 * configuration and the request tip configuration are never merged field by field.
 *
 * Combining [onScreenTip] and [suggestions] selects where the tip is collected:
 *
 * | onScreenTip | suggestions | Screen | Receipt tip area |
 * |---|---|---|---|
 * | true | provided | Tip screen with the given suggestions | None |
 * | true | null | Tip screen, custom amount only | None |
 * | false | provided | No tip screen | Suggested amounts, for a hand-written tip |
 * | false | null | No tip screen | Blank tip line, for a hand-written tip |
 *
 * The tip is only ever captured in one place. With [onScreenTip] enabled the amount is settled
 * on the tip screen, so the receipt carries no tip area at all. With [onScreenTip] disabled the
 * receipt takes over: it prints your [suggestions] when provided, or a blank tip line when not.
 * The request configuration replaces the host receipt tip settings as a whole and the two are
 * never combined.
 *
 * When [useHostConfig] is false, a field left at its default is treated as "not specified by the
 * request" and never falls back to the host value. Note that [tipMode] and [tipWithTax] are
 * non-null with defaults, so typed SDK requests with collection settings send both. A Sale
 * carrying only [allowTipAdjustment] omits both collection fields.
 *
 * Field setters update this instance and return it for chaining. Use [copy] for
 * independent top-level values, and finish updates before request submission.
 * Serialize writes and do not mutate instances used as hash collection keys.
 *
 * @author Tapro Team
 * @since 2025-01-XX
 */
class TipConfig(
    /**
     * Whether the whole tip configuration comes from the Tapro host (optional, default: false).
     * - false: the request fields below are used as-is, the host tip configuration is never read
     * - true: the host tip configuration is used as a whole and other collection fields are ignored
     */
    useHostConfig: Boolean = false,

    /**
     * Whether to enable on-screen tip prompt (optional, default: false).
     * - true: the terminal displays a tip input screen and the tip is captured on screen
     * - false: no tip screen is displayed and the tip is captured on the receipt instead, so the
     *   cardholder can write it by hand — the terminal prints the suggested tip amounts when
     *   [suggestions] is provided, or a blank tip line when it is null.
     *
     * This field is ignored when [useHostConfig] is true.
     */
    onScreenTip: Boolean = false,

    /**
     * Tip mode (optional, default: ON_SALE).
     * - ON_SALE: Tip is collected during the sale transaction
     * - AFTER_SALE: Tip is collected after the sale transaction
     *
     * This field is ignored when [useHostConfig] is true. When [useHostConfig] is false it is
     * used as-is and never falls back to the host tip mode.
     */
    tipMode: TipMode = TipMode.ON_SALE,

    /**
     * Whether tip calculation includes tax amount (optional, default: false).
     * When true, the tip percentage is calculated based on the amount including tax.
     *
     * This field is ignored when [useHostConfig] is true. When [useHostConfig] is false it is
     * used as-is and never falls back to the host setting.
     */
    tipWithTax: Boolean = false,

    /**
     * Tip suggestion options (optional).
     *
     * Where the suggestions are shown depends on [onScreenTip]:
     * - [onScreenTip] = true: the suggestions become the selectable tip options on the tip screen,
     *   and the receipt carries no tip area
     * - [onScreenTip] = false: the suggestions are printed on the receipt as suggested tip
     *   amounts and no tip screen is shown
     *
     * A null value means no suggestions are used; it never falls back to the host suggestions.
     * With [onScreenTip] = false and no suggestions, the receipt prints a blank tip line instead.
     */
    suggestions: TipSuggestions? = null
) {
    // Keep the original constructor and default-argument bridge for released Kotlin/Java clients.
    // A no-arg configuration keeps its legacy defaults until the caller sets the Sale switch.
    private enum class Contents { DEFAULTS, COLLECTION, ADJUSTMENT_ONLY }

    @Transient private var contents = Contents.COLLECTION

    constructor() : this(false, false, TipMode.ON_SALE, false, null) {
        contents = Contents.DEFAULTS
    }

    /** Sale adjustment policy. Omit all collection options to send just the switch. */
    constructor(
        useHostConfig: Boolean? = null,
        onScreenTip: Boolean? = null,
        tipMode: TipMode? = null,
        tipWithTax: Boolean? = null,
        suggestions: TipSuggestions? = null,
        allowTipAdjustment: Boolean?
    ) : this(useHostConfig ?: false, onScreenTip ?: false, tipMode ?: TipMode.ON_SALE, tipWithTax ?: false, suggestions) {
        if (useHostConfig == null && onScreenTip == null && tipMode == null && tipWithTax == null && suggestions == null) {
            contents = Contents.ADJUSTMENT_ONLY
        }
        this.allowTipAdjustment = allowTipAdjustment
    }

    /**
     * Optional policy for an online semi-integrated card Sale. The SDK sends explicit true or
     * false and omits a null value. When [useHostConfig] is true, Tapro terminals that support
     * sign-in policy forward the sign-in value, even if this request specifies another value.
     * They omit the processor field when sign-in supplies no value. When [useHostConfig] is
     * false or omitted, the terminal forwards the request value. Older terminals that support
     * only the per-Sale switch forward the request value in both modes.
     */
    var allowTipAdjustment: Boolean? = null
        private set

    internal val isAdjustmentOnly: Boolean get() = contents == Contents.ADJUSTMENT_ONLY

    fun setAllowTipAdjustment(value: Boolean?): TipConfig = apply {
        if (contents == Contents.DEFAULTS) contents = Contents.ADJUSTMENT_ONLY
        allowTipAdjustment = value
    }

    var useHostConfig: Boolean = useHostConfig
        private set

    var onScreenTip: Boolean = onScreenTip
        private set

    var tipMode: TipMode = tipMode
        private set

    var tipWithTax: Boolean = tipWithTax
        private set

    var suggestions: TipSuggestions? = suggestions
        private set

    /**
     * Sets the configuration source flag.
     *
     * @param useHostConfig true to use the host tip configuration as a whole
     * @return this TipConfig instance for method chaining
     */
    fun setUseHostConfig(useHostConfig: Boolean): TipConfig = apply {
        contents = Contents.COLLECTION
        this.useHostConfig = useHostConfig
    }

    /**
     * Sets the on-screen tip flag.
     *
     * @param onScreenTip whether to enable on-screen tip
     * @return this TipConfig instance for method chaining
     */
    fun setOnScreenTip(onScreenTip: Boolean): TipConfig = apply {
        contents = Contents.COLLECTION
        this.onScreenTip = onScreenTip
    }

    /**
     * Sets the tip mode.
     *
     * @param tipMode the tip mode
     * @return this TipConfig instance for method chaining
     */
    fun setTipMode(tipMode: TipMode): TipConfig = apply {
        contents = Contents.COLLECTION
        this.tipMode = tipMode
    }

    /**
     * Sets the tip with tax flag.
     *
     * @param tipWithTax whether tip includes tax
     * @return this TipConfig instance for method chaining
     */
    fun setTipWithTax(tipWithTax: Boolean): TipConfig = apply {
        contents = Contents.COLLECTION
        this.tipWithTax = tipWithTax
    }

    /**
     * Sets the tip suggestions.
     *
     * @param suggestions the tip suggestions configuration
     * @return this TipConfig instance for method chaining
     */
    fun setSuggestions(suggestions: TipSuggestions): TipConfig = apply {
        contents = Contents.COLLECTION
        this.suggestions = suggestions
    }

    /** Copy the collection intent as well as the values, including a switch-only Sale. */
    fun copy(): TipConfig = copy(useHostConfig = useHostConfig).also { it.contents = contents }

    /** Copy with collection settings. Even a supplied default value selects collection. */
    fun copy(
        useHostConfig: Boolean = this.useHostConfig,
        onScreenTip: Boolean = this.onScreenTip,
        tipMode: TipMode = this.tipMode,
        tipWithTax: Boolean = this.tipWithTax,
        suggestions: TipSuggestions? = this.suggestions
    ): TipConfig = TipConfig(
        useHostConfig = useHostConfig,
        onScreenTip = onScreenTip,
        tipMode = tipMode,
        tipWithTax = tipWithTax,
        suggestions = suggestions
    ).also { it.allowTipAdjustment = allowTipAdjustment }

    operator fun component1(): Boolean = useHostConfig
    operator fun component2(): Boolean = onScreenTip
    operator fun component3(): TipMode = tipMode
    operator fun component4(): Boolean = tipWithTax
    operator fun component5(): TipSuggestions? = suggestions

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TipConfig) return false
        return useHostConfig == other.useHostConfig &&
            onScreenTip == other.onScreenTip &&
            tipMode == other.tipMode &&
            tipWithTax == other.tipWithTax &&
            suggestions == other.suggestions &&
            allowTipAdjustment == other.allowTipAdjustment && isAdjustmentOnly == other.isAdjustmentOnly
    }

    override fun hashCode(): Int {
        var result = (if (useHostConfig) 1 else 0)
        result = 31 * result + (if (onScreenTip) 1 else 0)
        result = 31 * result + tipMode.hashCode()
        result = 31 * result + (if (tipWithTax) 1 else 0)
        result = 31 * result + (suggestions?.hashCode() ?: 0)
        if (allowTipAdjustment != null || isAdjustmentOnly) {
            result = 31 * result + (allowTipAdjustment?.hashCode() ?: 0)
            result = 31 * result + isAdjustmentOnly.hashCode()
        }
        return result
    }

    override fun toString(): String {
        val adjustment = allowTipAdjustment?.let { ", allowTipAdjustment=$it" }.orEmpty()
        return "TipConfig(useHostConfig=$useHostConfig, onScreenTip=$onScreenTip, tipMode=$tipMode, tipWithTax=$tipWithTax, suggestions=$suggestions$adjustment)"
    }

}
