package com.sunmi.tapro.taplink.sdk.enums

/** Per-sale Store-and-Forward routing policy. A null value means online-first with confirmation. */
enum class SafMode {
    ONLINE_ONLY,
    OFFLINE_ONLY
}

/** Evidence of local acceptance or a confirmed local void. */
enum class SafStatus {
    APPROVED,
    VOIDED
}

/** Determines whether Tapro or the integrating application initiates Pending uploads. */
enum class SafUploadMode {
    AUTO,
    MANUAL
}

/** Lifecycle of an asynchronous upload-all operation. */
enum class SafUploadTaskStatus {
    RUNNING,
    COMPLETED,
    COMPLETED_WITH_PENDING
}
