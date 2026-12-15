package com.sunmi.tapro.taplink.sdk.model.common

import java.math.BigDecimal

/**
 * Surcharge rate configuration for a SALE (rate mode).
 *
 * Use this when the integrator can record a rate but cannot calculate the amount. Tapro calculates
 * the surcharge amount as `base amount (minor units) x rate / 100`, rounded down to a whole minor
 * unit, and applies the card-type and rate-limit checks. The integrator must not send
 * `amount.surchargeAmount` together with this configuration; the two modes are mutually exclusive
 * (a `surchargeAmount` of 0 also counts as sent).
 *
 * | useHostConfig | surchargeRate | Effective rate |
 * |---|---|---|
 * | true | ignored (not read, not validated) | the surcharge rate configured on the Tapro terminal |
 * | false | required, greater than 0 | [surchargeRate] |
 *
 * Neither the SDK nor Tapro applies a rate cap; the integrator is responsible for a lawful rate.
 * When the terminal has no surcharge rate configured ([useHostConfig] = true) or the calculated
 * amount is 0, Tapro applies no surcharge and the sale continues. Only SALE supports this configuration.
 *
 * Field setters update this instance and return it for chaining. Use [copy] for an independent
 * value, and finish updates before request submission.
 */
class SurchargeConfig(
    /**
     * true: use the surcharge rate configured on the Tapro terminal and ignore [surchargeRate].
     * false (default): use [surchargeRate].
     */
    useHostConfig: Boolean = false,

    /**
     * Surcharge rate as a percentage, for example `3.5` means 3.5%. Required and greater than 0 when
     * [useHostConfig] is false; ignored when it is true.
     */
    surchargeRate: BigDecimal? = null
) {
    var useHostConfig: Boolean = useHostConfig
        private set

    var surchargeRate: BigDecimal? = surchargeRate
        private set

    fun setUseHostConfig(useHostConfig: Boolean): SurchargeConfig = apply { this.useHostConfig = useHostConfig }

    fun setSurchargeRate(surchargeRate: BigDecimal?): SurchargeConfig = apply { this.surchargeRate = surchargeRate }

    fun copy(
        useHostConfig: Boolean = this.useHostConfig,
        surchargeRate: BigDecimal? = this.surchargeRate
    ): SurchargeConfig = SurchargeConfig(useHostConfig, surchargeRate)

    operator fun component1(): Boolean = useHostConfig
    operator fun component2(): BigDecimal? = surchargeRate

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SurchargeConfig) return false
        return useHostConfig == other.useHostConfig && surchargeRate == other.surchargeRate
    }

    override fun hashCode(): Int = 31 * useHostConfig.hashCode() + (surchargeRate?.hashCode() ?: 0)

    override fun toString(): String = "SurchargeConfig(useHostConfig=$useHostConfig, surchargeRate=$surchargeRate)"
}
