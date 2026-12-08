package com.catholicstudio.bibleverseposter.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
import kotlin.math.abs
import kotlin.math.hypot

data class DragSnapResult(
    val centerXFraction: Float,
    val centerYFraction: Float,
    val snapVerticalCenter: Boolean,
    val snapHorizontalCenter: Boolean
)

object PosterGeometryCalculator {

    private const val SAFE_EDGE_INSET_FRACTION = 0.04f
    private const val SNAP_THRESHOLD_FRACTION = 0.022f

    fun computeBlockRect(
        config: TextBlockConfig,
        measuredHeightPx: Float,
        canvasWidthPx: Float,
        canvasHeightPx: Float
    ): Rect {
        if (canvasWidthPx <= 0f || canvasHeightPx <= 0f) {
            return Rect.Zero
        }
        val clamped = config.clamped()
        val marginX = canvasWidthPx * SAFE_EDGE_INSET_FRACTION
        val marginY = canvasHeightPx * SAFE_EDGE_INSET_FRACTION

        val maxAllowedWidth = (canvasWidthPx - marginX * 2f).coerceAtLeast(1f)
        val blockWidth = (canvasWidthPx * clamped.widthFraction).coerceIn(24f, maxAllowedWidth)
        val maxAllowedHeight = (canvasHeightPx - marginY * 2f).coerceAtLeast(1f)
        val blockHeight = measuredHeightPx.coerceIn(16f, maxAllowedHeight)

        val desiredLeft = canvasWidthPx * clamped.centerXFraction - blockWidth / 2f
        val desiredTop = canvasHeightPx * clamped.centerYFraction - blockHeight / 2f

        val clampedLeft = desiredLeft.coerceIn(marginX, (canvasWidthPx - marginX - blockWidth).coerceAtLeast(marginX))
        val clampedTop = desiredTop.coerceIn(marginY, (canvasHeightPx - marginY - blockHeight).coerceAtLeast(marginY))

        return Rect(
            left = clampedLeft,
            top = clampedTop,
            right = clampedLeft + blockWidth,
            bottom = clampedTop + blockHeight
        )
    }

    fun computeSnappedDragPosition(
        target: PosterTextBlockTarget,
        rawCenterXFraction: Float,
        rawCenterYFraction: Float,
        editorState: PosterEditorState
    ): DragSnapResult {
        val currentConfig = editorState.blockFor(target)
        val clamped = currentConfig.copy(
            centerXFraction = rawCenterXFraction,
            centerYFraction = rawCenterYFraction
        ).clamped()

        var finalX = clamped.centerXFraction
        var finalY = clamped.centerYFraction
        var snapV = false
        var snapH = false

        if (abs(finalX - 0.50f) <= SNAP_THRESHOLD_FRACTION) {
            finalX = 0.50f
            snapV = true
        } else if (target != PosterTextBlockTarget.VERSE) {
            val verseX = editorState.verseBlock.centerXFraction
            if (abs(finalX - verseX) <= SNAP_THRESHOLD_FRACTION) {
                finalX = verseX
            }
        }

        if (abs(finalY - 0.50f) <= SNAP_THRESHOLD_FRACTION) {
            finalY = 0.50f
            snapH = true
        }

        val finalClamped = currentConfig.copy(
            centerXFraction = finalX,
            centerYFraction = finalY
        ).clamped()

        return DragSnapResult(
            centerXFraction = finalClamped.centerXFraction,
            centerYFraction = finalClamped.centerYFraction,
            snapVerticalCenter = snapV,
            snapHorizontalCenter = snapH
        )
    }

    fun findHitBlock(
        tapOffset: Offset,
        blockRects: Map<PosterTextBlockTarget, Rect>,
        hitPaddingPx: Float = 14f
    ): PosterTextBlockTarget? {
        val priorityOrder = listOf(
            PosterTextBlockTarget.SIGNATURE,
            PosterTextBlockTarget.REFLECTION,
            PosterTextBlockTarget.REFERENCE,
            PosterTextBlockTarget.VERSE
        )
        return priorityOrder.firstOrNull { target ->
            val rect = blockRects[target] ?: return@firstOrNull false
            rect.inflate(hitPaddingPx).contains(tapOffset)
        }
    }

    fun isNearResizeHandle(
        pointerOffset: Offset,
        selectedRect: Rect?,
        handleRadiusPx: Float = 36f
    ): Boolean {
        if (selectedRect == null) return false
        val handleCenter = Offset(selectedRect.right, selectedRect.bottom)
        return hypot(pointerOffset.x - handleCenter.x, pointerOffset.y - handleCenter.y) <= handleRadiusPx
    }

    fun computeCombinedTextPanelRect(
        blockRects: Map<PosterTextBlockTarget, Rect>,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        paddingPx: Float
    ): Rect? {
        if (blockRects.isEmpty() || canvasWidthPx <= 0f || canvasHeightPx <= 0f) return null
        var minLeft = Float.MAX_VALUE
        var minTop = Float.MAX_VALUE
        var maxRight = Float.MIN_VALUE
        var maxBottom = Float.MIN_VALUE

        blockRects.values.forEach { rect ->
            if (!rect.isEmpty) {
                minLeft = minOf(minLeft, rect.left)
                minTop = minOf(minTop, rect.top)
                maxRight = maxOf(maxRight, rect.right)
                maxBottom = maxOf(maxBottom, rect.bottom)
            }
        }
        if (minLeft == Float.MAX_VALUE) return null

        val marginX = canvasWidthPx * 0.03f
        val marginY = canvasHeightPx * 0.03f
        return Rect(
            left = (minLeft - paddingPx).coerceAtLeast(marginX),
            top = (minTop - paddingPx).coerceAtLeast(marginY),
            right = (maxRight + paddingPx).coerceAtMost(canvasWidthPx - marginX),
            bottom = (maxBottom + paddingPx).coerceAtMost(canvasHeightPx - marginY)
        )
    }
}
