package com.shilapi.xcertplay.hud

/** Only limits diagnostic serialization; navigation writes, cleanup and lease renewal are independent. */
internal class HudDiagnosticPublication {
    private var previous: List<Any?>? = null
    private var publishedNs = 0L

    fun shouldPublish(signature: List<Any?>, nowNs: Long, idle: Boolean): Boolean {
        val interval = if (idle) 5_000_000_000L else 1_000_000_000L
        if (signature == previous && nowNs - publishedNs in 0 until interval) return false
        previous = signature
        publishedNs = nowNs
        return true
    }
}
