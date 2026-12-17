package com.sunmi.tapro.taplink.sdk.enums

/**
 * Host result-page display policy.
 *
 * Configured once on [com.sunmi.tapro.taplink.sdk.config.TaplinkConfig] and applied to every
 * transaction request sent by that SDK instance. See SPEC-SDK-RESULT-DISPLAY-001.
 */
enum class ResultDisplay {
    /**
     * Ask the Host to show its result page (default; the Host's existing result-page behavior).
     * Sent explicitly as `"AUTO"`; a Host that supports the key shows the result page.
     */
    AUTO,

    /**
     * Ask the Host not to show its result page.
     * Requires a Host version that supports it; older Hosts ignore the key.
     */
    SKIP,
}
