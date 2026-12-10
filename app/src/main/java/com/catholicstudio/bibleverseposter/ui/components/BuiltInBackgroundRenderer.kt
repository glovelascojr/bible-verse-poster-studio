package com.catholicstudio.bibleverseposter.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import com.catholicstudio.bibleverseposter.domain.model.BuiltInBackgroundDesign
import com.catholicstudio.bibleverseposter.domain.model.BuiltInMotif
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun PosterBackgroundSurface(
    item: PosterBackgroundItem,
    useThumbnailForImported: Boolean,
    modifier: Modifier = Modifier
) {
    when (item) {
        is PosterBackgroundItem.BuiltIn -> {
            BuiltInBackgroundPreview(
                design = item.design,
                modifier = modifier
            )
        }
        is PosterBackgroundItem.Imported -> {
            val targetPath = if (useThumbnailForImported) {
                item.imported.thumbnailPath
            } else {
                item.imported.filePath
            }
            val maxEdge = if (useThumbnailForImported) 360 else 1080
            val bitmapState = produceState<ImageBitmap?>(initialValue = null, targetPath, maxEdge) {
                value = BackgroundBitmapCache.loadSampled(targetPath, maxEdge)
            }
            val loaded = bitmapState.value
            if (loaded != null) {
                Image(
                    bitmap = loaded,
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = modifier
                )
            } else {
                Box(
                    modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
            }
        }
        is PosterBackgroundItem.Stock -> {
            val maxEdge = if (useThumbnailForImported) 360 else 1080
            val loaded = remember(item.metadata.stableId, maxEdge) {
                BackgroundBitmapCache.getCachedStockImageBitmap(item.metadata.stableId, maxEdge)
            }
            if (loaded != null) {
                Image(
                    bitmap = loaded,
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = modifier
                )
            } else {
                Box(
                    modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
            }
        }
    }
}

@Composable
fun BuiltInBackgroundPreview(
    design: BuiltInBackgroundDesign,
    modifier: Modifier = Modifier
) {
    val primary = Color(design.primaryColorHex)
    val secondary = Color(design.secondaryColorHex)
    val accent = Color(design.accentColorHex)

    Box(
        modifier = modifier.background(
            Brush.linearGradient(colors = listOf(primary, secondary))
        )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawMotif(design.motif, accent, primary, secondary)
        }
    }
}

private fun DrawScope.drawMotif(
    motif: BuiltInMotif,
    accent: Color,
    primary: Color,
    secondary: Color
) {
    val w = size.width
    val h = size.height
    val m = minOf(w, h)
    val thin = Stroke(width = maxOf(1.5f, m * 0.009f))
    val medium = Stroke(width = maxOf(2f, m * 0.015f))

    when (motif) {
        BuiltInMotif.DOUBLE_MISSAL_CROSS -> {
            drawRect(accent.copy(alpha = 0.35f), Offset(w * 0.08f, h * 0.08f), Size(w * 0.84f, h * 0.84f), style = thin)
            drawRect(accent.copy(alpha = 0.22f), Offset(w * 0.12f, h * 0.12f), Size(w * 0.76f, h * 0.76f), style = thin)
            drawLatinCross(w * 0.5f, h * 0.38f, m * 0.26f, accent.copy(alpha = 0.55f), m * 0.018f)
        }
        BuiltInMotif.ARCHED_MANUSCRIPT -> {
            drawRoundRect(
                color = accent.copy(alpha = 0.38f),
                topLeft = Offset(w * 0.12f, h * 0.10f),
                size = Size(w * 0.76f, h * 0.80f),
                cornerRadius = CornerRadius(w * 0.38f, w * 0.38f),
                style = medium
            )
            drawLine(accent.copy(alpha = 0.25f), Offset(w * 0.22f, h * 0.78f), Offset(w * 0.78f, h * 0.78f), 2f)
        }
        BuiltInMotif.FLEUR_CORNER_HALO -> {
            drawCircle(accent.copy(alpha = 0.22f), m * 0.28f, Offset(w * 0.5f, h * 0.45f), style = medium)
            drawCircle(accent.copy(alpha = 0.14f), m * 0.34f, Offset(w * 0.5f, h * 0.45f), style = thin)
            drawCornerDots(w, h, m * 0.025f, accent.copy(alpha = 0.45f))
        }
        BuiltInMotif.GOTHIC_ARCH_VIGNETTE -> {
            val arch = Path().apply {
                moveTo(w * 0.14f, h * 0.88f)
                lineTo(w * 0.14f, h * 0.42f)
                quadraticTo(w * 0.5f, h * 0.06f, w * 0.86f, h * 0.42f)
                lineTo(w * 0.86f, h * 0.88f)
            }
            drawPath(arch, accent.copy(alpha = 0.42f), style = medium)
        }
        BuiltInMotif.CHI_RHO_LINEN -> {
            // Subtle weave lines + Chi-Rho emblem
            for (i in 1..6) {
                val y = h * (i / 7f)
                drawLine(accent.copy(alpha = 0.06f), Offset(0f, y), Offset(w, y), 1.5f)
            }
            val cx = w * 0.5f
            val cy = h * 0.36f
            val r = m * 0.16f
            drawCircle(accent.copy(alpha = 0.28f), r, Offset(cx, cy), style = thin)
            drawLine(accent.copy(alpha = 0.42f), Offset(cx, cy - r * 0.85f), Offset(cx, cy + r * 0.85f), 2.5f)
            drawLine(accent.copy(alpha = 0.42f), Offset(cx - r * 0.6f, cy - r * 0.4f), Offset(cx + r * 0.6f, cy + r * 0.4f), 2.5f)
            drawLine(accent.copy(alpha = 0.42f), Offset(cx + r * 0.6f, cy - r * 0.4f), Offset(cx - r * 0.6f, cy + r * 0.4f), 2.5f)
        }
        BuiltInMotif.LITURGICAL_RIBBON -> {
            drawRect(accent.copy(alpha = 0.14f), Offset(w * 0.14f, 0f), Size(w * 0.05f, h))
            drawRect(accent.copy(alpha = 0.14f), Offset(w * 0.81f, 0f), Size(w * 0.05f, h))
            drawLine(accent.copy(alpha = 0.4f), Offset(w * 0.22f, h * 0.14f), Offset(w * 0.78f, h * 0.14f), 2.5f)
            drawLine(accent.copy(alpha = 0.4f), Offset(w * 0.22f, h * 0.86f), Offset(w * 0.78f, h * 0.86f), 2.5f)
        }
        BuiltInMotif.DAWN_SUNBEAMS -> {
            val sun = Offset(w * 0.5f, h * 0.14f)
            drawCircle(accent.copy(alpha = 0.22f), m * 0.22f, sun)
            listOf(-0.45f, -0.25f, -0.08f, 0.08f, 0.25f, 0.45f).forEach { spread ->
                drawLine(accent.copy(alpha = 0.20f), sun, Offset(w * (0.5f + spread), h), m * 0.015f)
            }
        }
        BuiltInMotif.CONCENTRIC_GLORY -> {
            val c = Offset(w * 0.5f, h * 0.42f)
            listOf(0.14f, 0.26f, 0.38f, 0.50f).forEachIndexed { idx, factor ->
                drawCircle(accent.copy(alpha = 0.24f - idx * 0.04f), m * factor, c, style = thin)
            }
        }
        BuiltInMotif.CELESTIAL_SHAFTS -> {
            listOf(0.15f, 0.38f, 0.62f).forEach { startX ->
                val shaft = Path().apply {
                    moveTo(w * startX, 0f)
                    lineTo(w * (startX + 0.12f), 0f)
                    lineTo(w * (startX + 0.38f), h)
                    lineTo(w * (startX + 0.22f), h)
                    close()
                }
                drawPath(shaft, accent.copy(alpha = 0.13f))
            }
        }
        BuiltInMotif.GOLDEN_HORIZON_BLOOM -> {
            drawCircle(Color.White.copy(alpha = 0.24f), m * 0.36f, Offset(w * 0.5f, h * 0.62f))
            drawLine(accent.copy(alpha = 0.32f), Offset(w * 0.1f, h * 0.66f), Offset(w * 0.9f, h * 0.66f), 2f)
        }
        BuiltInMotif.STARLIGHT_VIGIL -> {
            val stars = listOf(0.18f to 0.22f, 0.78f to 0.18f, 0.34f to 0.35f, 0.66f to 0.42f, 0.22f to 0.68f, 0.82f to 0.74f)
            stars.forEachIndexed { idx, (sx, sy) ->
                drawCircle(accent.copy(alpha = if (idx % 2 == 0) 0.7f else 0.4f), m * (0.012f + (idx % 3) * 0.005f), Offset(w * sx, h * sy))
            }
            drawCircle(accent.copy(alpha = 0.18f), m * 0.22f, Offset(w * 0.5f, h * 0.28f), style = thin)
        }
        BuiltInMotif.ASCENDING_RAYS -> {
            val base = Offset(w * 0.5f, h * 0.92f)
            listOf(-0.4f, -0.2f, 0f, 0.2f, 0.4f).forEach { spread ->
                drawLine(accent.copy(alpha = 0.18f), base, Offset(w * (0.5f + spread), h * 0.08f), 2.5f)
            }
        }
        BuiltInMotif.OLIVE_BRANCH -> {
            val stem = Path().apply {
                moveTo(w * 0.18f, h * 0.85f)
                quadraticTo(w * 0.42f, h * 0.46f, w * 0.76f, h * 0.18f)
            }
            drawPath(stem, accent.copy(alpha = 0.48f), style = medium)
            listOf(0.32f to 0.64f, 0.46f to 0.46f, 0.60f to 0.30f).forEach { (lx, ly) ->
                drawOval(accent.copy(alpha = 0.36f), Offset(w * lx, h * ly), Size(m * 0.14f, m * 0.07f), style = thin)
            }
        }
        BuiltInMotif.CURVED_LILY -> {
            val stem = Path().apply {
                moveTo(w * 0.5f, h * 0.88f)
                quadraticTo(w * 0.46f, h * 0.58f, w * 0.52f, h * 0.34f)
            }
            drawPath(stem, accent.copy(alpha = 0.45f), style = medium)
            drawOval(accent.copy(alpha = 0.35f), Offset(w * 0.38f, h * 0.22f), Size(m * 0.14f, m * 0.20f), style = thin)
            drawOval(accent.copy(alpha = 0.35f), Offset(w * 0.50f, h * 0.22f), Size(m * 0.14f, m * 0.20f), style = thin)
        }
        BuiltInMotif.ROSETTE_CORNER -> {
            drawCircle(accent.copy(alpha = 0.24f), m * 0.18f, Offset(w * 0.16f, h * 0.16f), style = thin)
            drawCircle(accent.copy(alpha = 0.18f), m * 0.11f, Offset(w * 0.16f, h * 0.16f), style = thin)
            drawCircle(accent.copy(alpha = 0.24f), m * 0.18f, Offset(w * 0.84f, h * 0.84f), style = thin)
            drawCircle(accent.copy(alpha = 0.18f), m * 0.11f, Offset(w * 0.84f, h * 0.84f), style = thin)
        }
        BuiltInMotif.WHEAT_HARVEST -> {
            listOf(0.28f, 0.48f, 0.68f).forEachIndexed { idx, xPos ->
                drawLine(accent.copy(alpha = 0.36f), Offset(w * xPos, h * 0.88f), Offset(w * (xPos + 0.04f), h * (0.30f + idx * 0.06f)), 2.2f)
                drawOval(accent.copy(alpha = 0.30f), Offset(w * xPos - 6f, h * (0.28f + idx * 0.06f)), Size(12f, 22f))
            }
        }
        BuiltInMotif.VINEYARD_TENDRIL -> {
            val vine = Path().apply {
                moveTo(0f, h * 0.26f)
                cubicTo(w * 0.35f, h * 0.12f, w * 0.65f, h * 0.42f, w, h * 0.22f)
            }
            drawPath(vine, accent.copy(alpha = 0.42f), style = medium)
            drawCircle(accent.copy(alpha = 0.26f), m * 0.045f, Offset(w * 0.32f, h * 0.22f), style = thin)
            drawCircle(accent.copy(alpha = 0.26f), m * 0.045f, Offset(w * 0.68f, h * 0.30f), style = thin)
        }
        BuiltInMotif.LAVENDER_SPRIGS -> {
            listOf(0.22f, 0.78f).forEach { sx ->
                drawLine(accent.copy(alpha = 0.36f), Offset(w * sx, h * 0.82f), Offset(w * sx, h * 0.24f), 2f)
                for (step in 0..4) {
                    drawCircle(accent.copy(alpha = 0.34f), m * 0.022f, Offset(w * sx, h * (0.26f + step * 0.07f)))
                }
            }
        }
        BuiltInMotif.NOCTURNE_HAIRLINE_CROSS -> {
            drawRect(accent.copy(alpha = 0.34f), Offset(w * 0.1f, h * 0.1f), Size(w * 0.8f, h * 0.8f), style = thin)
            drawLatinCross(w * 0.5f, h * 0.42f, m * 0.3f, accent.copy(alpha = 0.56f), m * 0.016f)
        }
        BuiltInMotif.ARCHITECTURAL_FLUTES -> {
            for (i in 1..7) {
                val x = w * (i / 8f)
                drawLine(accent.copy(alpha = 0.12f), Offset(x, h * 0.08f), Offset(x, h * 0.92f), 2f)
            }
            drawLine(accent.copy(alpha = 0.45f), Offset(w * 0.15f, h * 0.16f), Offset(w * 0.85f, h * 0.16f), 2.5f)
        }
        BuiltInMotif.QUATREFOIL_MEDALLION -> {
            val cx = w * 0.5f
            val cy = h * 0.46f
            val r = m * 0.14f
            drawCircle(accent.copy(alpha = 0.34f), r, Offset(cx, cy - r * 0.7f), style = thin)
            drawCircle(accent.copy(alpha = 0.34f), r, Offset(cx, cy + r * 0.7f), style = thin)
            drawCircle(accent.copy(alpha = 0.34f), r, Offset(cx - r * 0.7f, cy), style = thin)
            drawCircle(accent.copy(alpha = 0.34f), r, Offset(cx + r * 0.7f, cy), style = thin)
        }
        BuiltInMotif.BRASS_INNER_RULE -> {
            drawRoundRect(accent.copy(alpha = 0.44f), Offset(w * 0.11f, h * 0.11f), Size(w * 0.78f, h * 0.78f), CornerRadius(14f, 14f), style = medium)
            drawLine(accent.copy(alpha = 0.25f), Offset(w * 0.25f, h * 0.5f), Offset(w * 0.75f, h * 0.5f), 1.5f)
        }
        BuiltInMotif.BRONZE_BRACKETS -> {
            val b = m * 0.14f
            val p = w * 0.12f
            val q = h * 0.12f
            // Top-left & bottom-right brackets
            drawLine(accent.copy(alpha = 0.5f), Offset(p, q), Offset(p + b, q), 3f)
            drawLine(accent.copy(alpha = 0.5f), Offset(p, q), Offset(p, q + b), 3f)
            drawLine(accent.copy(alpha = 0.5f), Offset(w - p, h - q), Offset(w - p - b, h - q), 3f)
            drawLine(accent.copy(alpha = 0.5f), Offset(w - p, h - q), Offset(w - p, h - q - b), 3f)
        }
        BuiltInMotif.SAPPHIRE_ARCH -> {
            drawRoundRect(
                color = accent.copy(alpha = 0.44f),
                topLeft = Offset(w * 0.16f, h * 0.12f),
                size = Size(w * 0.68f, h * 0.76f),
                cornerRadius = CornerRadius(w * 0.34f, w * 0.34f),
                style = thin
            )
            drawCircle(accent.copy(alpha = 0.4f), m * 0.025f, Offset(w * 0.5f, h * 0.22f))
        }
        BuiltInMotif.ALPINE_HORIZON -> {
            val ridge = Path().apply {
                moveTo(0f, h * 0.72f)
                lineTo(w * 0.28f, h * 0.46f)
                lineTo(w * 0.54f, h * 0.64f)
                lineTo(w * 0.80f, h * 0.40f)
                lineTo(w, h * 0.66f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(ridge, secondary.copy(alpha = 0.55f))
            drawLine(accent.copy(alpha = 0.35f), Offset(w * 0.12f, h * 0.82f), Offset(w * 0.88f, h * 0.82f), 2f)
        }
        BuiltInMotif.DESERT_DUNES -> {
            val dune1 = Path().apply {
                moveTo(0f, h * 0.68f)
                quadraticTo(w * 0.4f, h * 0.52f, w, h * 0.74f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawCircle(accent.copy(alpha = 0.42f), m * 0.13f, Offset(w * 0.72f, h * 0.26f))
            drawPath(dune1, secondary.copy(alpha = 0.45f))
        }
        BuiltInMotif.WATER_RIPPLES -> {
            drawLine(accent.copy(alpha = 0.28f), Offset(0f, h * 0.48f), Offset(w, h * 0.48f), 2f)
            listOf(0.58f, 0.68f, 0.78f).forEachIndexed { idx, y ->
                val inset = w * (0.18f + idx * 0.08f)
                drawLine(accent.copy(alpha = 0.28f), Offset(inset, h * y), Offset(w - inset, h * y), 2.5f)
            }
        }
        BuiltInMotif.EVERGREEN_VALLEY -> {
            val hill1 = Path().apply {
                moveTo(0f, h * 0.62f)
                lineTo(w * 0.45f, h * 0.76f)
                lineTo(w, h * 0.58f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(hill1, primary.copy(alpha = 0.55f))
            drawCircle(accent.copy(alpha = 0.22f), m * 0.16f, Offset(w * 0.5f, h * 0.28f))
        }
        BuiltInMotif.ROLLING_HILLS -> {
            val hills = Path().apply {
                moveTo(0f, h * 0.65f)
                cubicTo(w * 0.3f, h * 0.52f, w * 0.65f, h * 0.78f, w, h * 0.60f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(hills, secondary.copy(alpha = 0.52f))
        }
        BuiltInMotif.COASTAL_WAVES -> {
            drawCircle(accent.copy(alpha = 0.46f), m * 0.14f, Offset(w * 0.5f, h * 0.34f))
            listOf(0.58f, 0.70f, 0.82f).forEach { y ->
                val wave = Path().apply {
                    moveTo(0f, h * y)
                    quadraticTo(w * 0.25f, h * (y - 0.04f), w * 0.5f, h * y)
                    quadraticTo(w * 0.75f, h * (y + 0.04f), w, h * y)
                }
                drawPath(wave, accent.copy(alpha = 0.36f), style = thin)
            }
        }
        BuiltInMotif.STAINED_ROSE_WINDOW -> {
            val c = Offset(w * 0.5f, h * 0.44f)
            val r = m * 0.28f
            drawCircle(accent.copy(alpha = 0.42f), r, c, style = medium)
            drawCircle(accent.copy(alpha = 0.26f), r * 0.55f, c, style = thin)
            for (angleDeg in 0 until 360 step 45) {
                val rad = Math.toRadians(angleDeg.toDouble())
                drawLine(
                    accent.copy(alpha = 0.32f),
                    c,
                    Offset((c.x + r * cos(rad)).toFloat(), (c.y + r * sin(rad)).toFloat()),
                    2f
                )
            }
        }
        BuiltInMotif.CLOISTER_ARCHES -> {
            val archW = w * 0.24f
            listOf(0.11f, 0.38f, 0.65f).forEach { startX ->
                drawRoundRect(
                    color = accent.copy(alpha = 0.34f),
                    topLeft = Offset(w * startX, h * 0.28f),
                    size = Size(archW, h * 0.56f),
                    cornerRadius = CornerRadius(archW / 2f, archW / 2f),
                    style = thin
                )
            }
        }
        BuiltInMotif.BYZANTINE_HALO -> {
            val c = Offset(w * 0.5f, h * 0.38f)
            drawCircle(accent.copy(alpha = 0.48f), m * 0.22f, c, style = medium)
            drawLatinCross(c.x, c.y, m * 0.26f, accent.copy(alpha = 0.38f), m * 0.015f)
            drawCornerDots(w, h, m * 0.03f, accent.copy(alpha = 0.45f))
        }
        BuiltInMotif.GOTHIC_LANCET -> {
            listOf(0.22f, 0.56f).forEach { x ->
                val lancet = Path().apply {
                    moveTo(w * x, h * 0.85f)
                    lineTo(w * x, h * 0.38f)
                    quadraticTo(w * (x + 0.11f), h * 0.14f, w * (x + 0.22f), h * 0.38f)
                    lineTo(w * (x + 0.22f), h * 0.85f)
                    close()
                }
                drawPath(lancet, accent.copy(alpha = 0.35f), style = thin)
            }
        }
        BuiltInMotif.ILLUMINATED_FOLIO -> {
            drawRect(accent.copy(alpha = 0.28f), Offset(w * 0.07f, h * 0.07f), Size(w * 0.86f, h * 0.86f), style = medium)
            drawRect(accent.copy(alpha = 0.18f), Offset(w * 0.14f, h * 0.14f), Size(w * 0.72f, h * 0.72f), style = thin)
            drawCornerDots(w, h, m * 0.035f, accent.copy(alpha = 0.52f))
        }
        BuiltInMotif.DIAMOND_STAINED_GLASS -> {
            val cx = w * 0.5f
            val cy = h * 0.46f
            val dx = w * 0.28f
            val dy = h * 0.32f
            val diamond = Path().apply {
                moveTo(cx, cy - dy)
                lineTo(cx + dx, cy)
                lineTo(cx, cy + dy)
                lineTo(cx - dx, cy)
                close()
            }
            drawPath(diamond, accent.copy(alpha = 0.38f), style = medium)
            drawCircle(accent.copy(alpha = 0.28f), m * 0.12f, Offset(cx, cy), style = thin)
        }
    }
}

private fun DrawScope.drawLatinCross(
    centerX: Float,
    centerY: Float,
    height: Float,
    color: Color,
    strokeWidth: Float
) {
    val top = centerY - height * 0.45f
    val bottom = centerY + height * 0.55f
    val barY = centerY - height * 0.12f
    val halfArm = height * 0.32f
    drawLine(color, Offset(centerX, top), Offset(centerX, bottom), strokeWidth, StrokeCap.Round)
    drawLine(color, Offset(centerX - halfArm, barY), Offset(centerX + halfArm, barY), strokeWidth, StrokeCap.Round)
}

private fun DrawScope.drawCornerDots(
    w: Float,
    h: Float,
    radius: Float,
    color: Color
) {
    val insetX = w * 0.14f
    val insetY = h * 0.14f
    drawCircle(color, radius, Offset(insetX, insetY))
    drawCircle(color, radius, Offset(w - insetX, insetY))
    drawCircle(color, radius, Offset(insetX, h - insetY))
    drawCircle(color, radius, Offset(w - insetX, h - insetY))
}
