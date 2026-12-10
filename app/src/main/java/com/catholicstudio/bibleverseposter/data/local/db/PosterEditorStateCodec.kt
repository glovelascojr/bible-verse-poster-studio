package com.catholicstudio.bibleverseposter.data.local.db

import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundAdjustmentsConfig
import com.catholicstudio.bibleverseposter.domain.model.DecorativeElementsConfig
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.PosterTextAlign
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
import com.catholicstudio.bibleverseposter.domain.model.TextEffectsConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import org.json.JSONObject

object PosterEditorStateCodec {

    fun encode(state: PosterEditorState): String {
        val root = JSONObject()
        root.put("layoutPreset", state.layoutPreset.name)
        root.put("aspectRatio", state.aspectRatio.name)
        root.put("customAspectWidth", state.customAspectWidth.toDouble())
        root.put("customAspectHeight", state.customAspectHeight.toDouble())
        root.put("verseBlock", encodeBlock(state.verseBlock))
        root.put("referenceBlock", encodeBlock(state.referenceBlock))
        root.put("reflectionBlock", encodeBlock(state.reflectionBlock))
        root.put("signatureBlock", encodeBlock(state.signatureBlock))
        root.put("textEffects", encodeTextEffects(state.textEffects))
        root.put("decorativeElements", encodeDecorative(state.decorativeElements))
        root.put("backgroundAdjustments", encodeBackgroundAdjustments(state.backgroundAdjustments))
        state.stockBackground?.let { stock ->
            root.put("stockBackground", encodeStockBackground(stock))
        }
        return root.toString()
    }

    fun decodeOrDefault(json: String?): PosterEditorState {
        if (json.isNullOrBlank()) {
            return PosterLayoutPresetDefinitions.createDefaultEditorState()
        }
        return runCatching {
            val root = JSONObject(json)
            val preset = EditorLayoutPreset.fromStoredValue(root.optString("layoutPreset"))
            val defaults = PosterLayoutPresetDefinitions.forPreset(preset)
            PosterEditorState(
                layoutPreset = preset,
                aspectRatio = AspectRatioPreset.fromStoredValue(root.optString("aspectRatio")),
                customAspectWidth = root.optDouble("customAspectWidth", defaults.customAspectWidth.toDouble()).toFloat(),
                customAspectHeight = root.optDouble("customAspectHeight", defaults.customAspectHeight.toDouble()).toFloat(),
                verseBlock = decodeBlock(root.optJSONObject("verseBlock"), defaults.verseBlock),
                referenceBlock = decodeBlock(root.optJSONObject("referenceBlock"), defaults.referenceBlock),
                reflectionBlock = decodeBlock(root.optJSONObject("reflectionBlock"), defaults.reflectionBlock),
                signatureBlock = decodeBlock(root.optJSONObject("signatureBlock"), defaults.signatureBlock),
                textEffects = decodeTextEffects(root.optJSONObject("textEffects"), defaults.textEffects),
                decorativeElements = decodeDecorative(root.optJSONObject("decorativeElements"), defaults.decorativeElements),
                backgroundAdjustments = decodeBackgroundAdjustments(
                    root.optJSONObject("backgroundAdjustments"),
                    defaults.backgroundAdjustments
                ),
                stockBackground = decodeStockBackground(root.optJSONObject("stockBackground"))
            )
        }.getOrElse {
            PosterLayoutPresetDefinitions.createDefaultEditorState()
        }
    }

    private fun encodeBlock(block: TextBlockConfig): JSONObject {
        return JSONObject().apply {
            put("fontFamily", block.fontFamily.name)
            put("fontSizeSp", block.fontSizeSp.toDouble())
            put("isBold", block.isBold)
            put("isItalic", block.isItalic)
            put("colorArgb", block.colorArgb)
            put("textAlign", block.textAlign.name)
            put("lineSpacingMultiplier", block.lineSpacingMultiplier.toDouble())
            put("letterSpacingEm", block.letterSpacingEm.toDouble())
            put("opacity", block.opacity.toDouble())
            put("centerXFraction", block.centerXFraction.toDouble())
            put("centerYFraction", block.centerYFraction.toDouble())
            put("widthFraction", block.widthFraction.toDouble())
        }
    }

    private fun decodeBlock(obj: JSONObject?, fallback: TextBlockConfig): TextBlockConfig {
        if (obj == null) return fallback
        return TextBlockConfig(
            fontFamily = PosterFontFamily.fromStoredValue(obj.optString("fontFamily", fallback.fontFamily.name)),
            fontSizeSp = obj.optDouble("fontSizeSp", fallback.fontSizeSp.toDouble()).toFloat(),
            isBold = obj.optBoolean("isBold", fallback.isBold),
            isItalic = obj.optBoolean("isItalic", fallback.isItalic),
            colorArgb = obj.optLong("colorArgb", fallback.colorArgb),
            textAlign = PosterTextAlign.fromStoredValue(obj.optString("textAlign", fallback.textAlign.name)),
            lineSpacingMultiplier = obj.optDouble("lineSpacingMultiplier", fallback.lineSpacingMultiplier.toDouble()).toFloat(),
            letterSpacingEm = obj.optDouble("letterSpacingEm", fallback.letterSpacingEm.toDouble()).toFloat(),
            opacity = obj.optDouble("opacity", fallback.opacity.toDouble()).toFloat(),
            centerXFraction = obj.optDouble("centerXFraction", fallback.centerXFraction.toDouble()).toFloat(),
            centerYFraction = obj.optDouble("centerYFraction", fallback.centerYFraction.toDouble()).toFloat(),
            widthFraction = obj.optDouble("widthFraction", fallback.widthFraction.toDouble()).toFloat()
        ).clamped()
    }

    private fun encodeTextEffects(effects: TextEffectsConfig): JSONObject {
        return JSONObject().apply {
            put("shadowEnabled", effects.shadowEnabled)
            put("shadowRadiusDp", effects.shadowRadiusDp.toDouble())
            put("shadowColorArgb", effects.shadowColorArgb)
            put("outlineEnabled", effects.outlineEnabled)
            put("outlineWidthDp", effects.outlineWidthDp.toDouble())
            put("outlineColorArgb", effects.outlineColorArgb)
            put("panelEnabled", effects.panelEnabled)
            put("panelColorArgb", effects.panelColorArgb)
            put("panelOpacity", effects.panelOpacity.toDouble())
            put("panelCornerRadiusDp", effects.panelCornerRadiusDp.toDouble())
            put("contrastOverlayAlpha", effects.contrastOverlayAlpha.toDouble())
        }
    }

    private fun decodeTextEffects(obj: JSONObject?, fallback: TextEffectsConfig): TextEffectsConfig {
        if (obj == null) return fallback
        return TextEffectsConfig(
            shadowEnabled = obj.optBoolean("shadowEnabled", fallback.shadowEnabled),
            shadowRadiusDp = obj.optDouble("shadowRadiusDp", fallback.shadowRadiusDp.toDouble()).toFloat(),
            shadowColorArgb = obj.optLong("shadowColorArgb", fallback.shadowColorArgb),
            outlineEnabled = obj.optBoolean("outlineEnabled", fallback.outlineEnabled),
            outlineWidthDp = obj.optDouble("outlineWidthDp", fallback.outlineWidthDp.toDouble()).toFloat(),
            outlineColorArgb = obj.optLong("outlineColorArgb", fallback.outlineColorArgb),
            panelEnabled = obj.optBoolean("panelEnabled", fallback.panelEnabled),
            panelColorArgb = obj.optLong("panelColorArgb", fallback.panelColorArgb),
            panelOpacity = obj.optDouble("panelOpacity", fallback.panelOpacity.toDouble()).toFloat(),
            panelCornerRadiusDp = obj.optDouble("panelCornerRadiusDp", fallback.panelCornerRadiusDp.toDouble()).toFloat(),
            contrastOverlayAlpha = obj.optDouble("contrastOverlayAlpha", fallback.contrastOverlayAlpha.toDouble()).toFloat()
        ).clamped()
    }

    private fun encodeDecorative(decor: DecorativeElementsConfig): JSONObject {
        return JSONObject().apply {
            put("showCrossDivider", decor.showCrossDivider)
            put("crossDividerColorArgb", decor.crossDividerColorArgb)
            put("showGoldLines", decor.showGoldLines)
            put("showBorderFrame", decor.showBorderFrame)
            put("borderColorArgb", decor.borderColorArgb)
            put("borderThicknessDp", decor.borderThicknessDp.toDouble())
            put("showCornerAccents", decor.showCornerAccents)
            put("vignetteStrength", decor.vignetteStrength.toDouble())
        }
    }

    private fun decodeDecorative(obj: JSONObject?, fallback: DecorativeElementsConfig): DecorativeElementsConfig {
        if (obj == null) return fallback
        return DecorativeElementsConfig(
            showCrossDivider = obj.optBoolean("showCrossDivider", fallback.showCrossDivider),
            crossDividerColorArgb = obj.optLong("crossDividerColorArgb", fallback.crossDividerColorArgb),
            showGoldLines = obj.optBoolean("showGoldLines", fallback.showGoldLines),
            showBorderFrame = obj.optBoolean("showBorderFrame", fallback.showBorderFrame),
            borderColorArgb = obj.optLong("borderColorArgb", fallback.borderColorArgb),
            borderThicknessDp = obj.optDouble("borderThicknessDp", fallback.borderThicknessDp.toDouble()).toFloat(),
            showCornerAccents = obj.optBoolean("showCornerAccents", fallback.showCornerAccents),
            vignetteStrength = obj.optDouble("vignetteStrength", fallback.vignetteStrength.toDouble()).toFloat()
        ).clamped()
    }

    private fun encodeBackgroundAdjustments(bg: BackgroundAdjustmentsConfig): JSONObject {
        return JSONObject().apply {
            put("brightness", bg.brightness.toDouble())
            put("blurRadiusDp", bg.blurRadiusDp.toDouble())
            put("darkenOverlayAlpha", bg.darkenOverlayAlpha.toDouble())
            put("lightenOverlayAlpha", bg.lightenOverlayAlpha.toDouble())
            put("scale", bg.scale.toDouble())
            put("offsetXFraction", bg.offsetXFraction.toDouble())
            put("offsetYFraction", bg.offsetYFraction.toDouble())
        }
    }

    private fun decodeBackgroundAdjustments(
        obj: JSONObject?,
        fallback: BackgroundAdjustmentsConfig
    ): BackgroundAdjustmentsConfig {
        if (obj == null) return fallback
        return BackgroundAdjustmentsConfig(
            brightness = obj.optDouble("brightness", fallback.brightness.toDouble()).toFloat(),
            blurRadiusDp = obj.optDouble("blurRadiusDp", fallback.blurRadiusDp.toDouble()).toFloat(),
            darkenOverlayAlpha = obj.optDouble("darkenOverlayAlpha", fallback.darkenOverlayAlpha.toDouble()).toFloat(),
            lightenOverlayAlpha = obj.optDouble("lightenOverlayAlpha", fallback.lightenOverlayAlpha.toDouble()).toFloat(),
            scale = obj.optDouble("scale", fallback.scale.toDouble()).toFloat(),
            offsetXFraction = obj.optDouble("offsetXFraction", fallback.offsetXFraction.toDouble()).toFloat(),
            offsetYFraction = obj.optDouble("offsetYFraction", fallback.offsetYFraction.toDouble()).toFloat()
        ).clamped()
    }

    private fun encodeStockBackground(stock: StockPosterBackgroundMetadata): JSONObject {
        return JSONObject().apply {
            put("stableId", stock.stableId)
            put("provider", stock.provider.id)
            put("providerImageId", stock.providerImageId)
            stock.title?.let { put("title", it) }
            put("previewUrl", stock.previewUrl)
            stock.regularUrl?.let { put("regularUrl", it) }
            stock.downloadUrl?.let { put("downloadUrl", it) }
            stock.sourcePageUrl?.let { put("sourcePageUrl", it) }
            put("widthPx", stock.widthPx)
            put("heightPx", stock.heightPx)
            stock.photographerName?.let { put("photographerName", it) }
            stock.photographerProfileUrl?.let { put("photographerProfileUrl", it) }
            put("attributionText", stock.attributionText)
            put("licenseName", stock.licenseName)
            stock.licenseUrl?.let { put("licenseUrl", it) }
            stock.downloadTrackingEndpoint?.let { put("downloadTrackingEndpoint", it) }
            put("requiresDownloadTracking", stock.requiresDownloadTracking)
            put("requiresVisibleExportCredit", stock.requiresVisibleExportCredit)
            put("showCreditOnPoster", stock.showCreditOnPoster)
            stock.trackedActionId?.let { put("trackedActionId", it) }
        }
    }

    private fun decodeStockBackground(obj: JSONObject?): StockPosterBackgroundMetadata? {
        if (obj == null) return null
        val provider = StockImageProvider.fromId(obj.optString("provider")) ?: return null
        val policy = StockProviderCompliancePolicy.forProvider(provider)
        val imageId = obj.optString("providerImageId").trim().takeIf { it.isNotEmpty() } ?: return null
        val stableId = obj.optString("stableId").trim().ifEmpty { "${provider.id}:$imageId" }
        val previewUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(obj.optString("previewUrl")) ?: ""
        val requiresTracking = policy.capabilities.requiresDownloadTracking ||
            obj.optBoolean("requiresDownloadTracking", policy.requiresDownloadTracking)
        val requiresVisibleCredit = policy.capabilities.requiresVisibleExportCredit ||
            obj.optBoolean("requiresVisibleExportCredit", policy.capabilities.requiresVisibleExportCredit)
        val showCredit = if (policy.capabilities.allowsUserToHideExportCredit) {
            obj.optBoolean("showCreditOnPoster", requiresVisibleCredit)
        } else {
            true
        }
        return StockPosterBackgroundMetadata(
            stableId = stableId,
            provider = provider,
            providerImageId = imageId,
            title = obj.optString("title").trim().takeIf { it.isNotEmpty() },
            previewUrl = previewUrl,
            regularUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(obj.optString("regularUrl")),
            downloadUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(obj.optString("downloadUrl")),
            sourcePageUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(obj.optString("sourcePageUrl")),
            widthPx = obj.optInt("widthPx", 1080).coerceAtLeast(1),
            heightPx = obj.optInt("heightPx", 1350).coerceAtLeast(1),
            photographerName = obj.optString("photographerName").trim().takeIf { it.isNotEmpty() },
            photographerProfileUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(obj.optString("photographerProfileUrl")),
            attributionText = obj.optString("attributionText").trim().ifEmpty {
                "Photo from ${provider.displayName}"
            },
            licenseName = obj.optString("licenseName").trim().ifEmpty {
                policy.defaultLicenseInfo().licenseName
            },
            licenseUrl = StockUrlValidator.sanitizeHttpsUrlOrNull(obj.optString("licenseUrl")),
            downloadTrackingEndpoint = StockUrlValidator.sanitizeHttpsUrlOrNull(obj.optString("downloadTrackingEndpoint")),
            requiresDownloadTracking = requiresTracking,
            requiresVisibleExportCredit = requiresVisibleCredit,
            showCreditOnPoster = showCredit,
            trackedActionId = obj.optString("trackedActionId").trim().takeIf { it.isNotEmpty() }
        )
    }
}
