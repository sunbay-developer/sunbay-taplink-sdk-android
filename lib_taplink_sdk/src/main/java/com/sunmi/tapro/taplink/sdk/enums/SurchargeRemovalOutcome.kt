package com.sunmi.tapro.taplink.sdk.enums

/** Final answer to a Debit surcharge removal prompt. */
enum class SurchargeRemovalOutcome {
    /** The surcharge was removed and the transaction continues. */
    REMOVED,

    /** The transaction was cancelled (explicit reject or no answer within the window). */
    CANCELLED
}

/** Who produced the answer that Tapro applied. */
enum class SurchargeRemovalSource {
    /** Confirmed on the Tapro terminal dialog. */
    TERMINAL,

    /** Confirmed through [com.sunmi.tapro.taplink.sdk.callback.SurchargeRemovalDecision]. */
    POS,

    /** No answer arrived within the confirmation window. */
    TIMEOUT
}
