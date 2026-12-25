package com.metrolist.shared.utils

object LogBridge {
    var sink: (
        (level: String, tag: String, message: String, throwable: Throwable?) -> Unit
    )? = null

    /** Lines about the sign-in, which are kept without detailed logging too. */
    var signInSink: ((tag: String, message: String) -> Unit)? = null
}
