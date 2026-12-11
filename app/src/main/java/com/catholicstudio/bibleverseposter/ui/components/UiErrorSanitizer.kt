package com.catholicstudio.bibleverseposter.ui.components

import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator

internal object UiErrorSanitizer {
    private val LOCAL_PATH_REGEX = Regex(
        """(/(?:data|storage|mnt|cache|sdcard|emulated|proc|sys|system|vendor|root|tmp|var)[^\s"'()\[\]]+)"""
    )

    fun sanitize(rawMessage: String?, fallback: String): String {
        val raw = rawMessage?.replace('\n', ' ')?.replace('\r', ' ')?.trim()
        if (raw.isNullOrEmpty()) return fallback
        val secretScrubbed = StockUrlValidator.sanitizeLogMessage(raw)
        val pathScrubbed = LOCAL_PATH_REGEX.replace(secretScrubbed, "[local storage]").trim()
        if (pathScrubbed.isEmpty()) return fallback
        return if (pathScrubbed.length > 240) {
            pathScrubbed.take(237) + "…"
        } else {
            pathScrubbed
        }
    }
}
