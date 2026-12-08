package com.catholicstudio.bibleverseposter.data.local.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.catholicstudio.bibleverseposter.domain.model.BuiltInBackgroundDesign
import com.catholicstudio.bibleverseposter.domain.model.BuiltInMotif
import kotlin.math.cos
import kotlin.math.sin

object BuiltInBackgroundBitmapDrawer {

    fun draw(
        canvas: Canvas,
        design: BuiltInBackgroundDesign,
        width: Float,
        height: Float
    ) {
        val primary = design.primaryColorHex.toInt()
        val secondary = design.secondaryColorHex.toInt()
        val accent = design.accentColorHex.toInt()

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                width,
                height,
                primary,
                secondary,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width, height, bgPaint)

        drawMotif(canvas, design.motif, accent, primary, secondary, width, height)
    }

    private fun withAlpha(argb: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        return (argb and 0x00FFFFFF) or (a shl 24)
    }

    private fun strokePaint(argb: Int, alpha: Float, strokeWidthPx: Float): Paint {
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(argb, alpha)
            style = Paint.Style.STROKE
            strokeWidth = strokeWidthPx
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }

    private fun fillPaint(argb: Int, alpha: Float): Paint {
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(argb, alpha)
            style = Paint.Style.FILL
        }
    }

    private fun drawMotif(
        canvas: Canvas,
        motif: BuiltInMotif,
        accent: Int,
        primary: Int,
        secondary: Int,
        w: Float,
        h: Float
    ) {
        val m = minOf(w, h)
        val thinW = maxOf(1.5f, m * 0.009f)
        val mediumW = maxOf(2f, m * 0.015f)

        when (motif) {
            BuiltInMotif.DOUBLE_MISSAL_CROSS -> {
                canvas.drawRect(w * 0.08f, h * 0.08f, w * 0.92f, h * 0.92f, strokePaint(accent, 0.35f, thinW))
                canvas.drawRect(w * 0.12f, h * 0.12f, w * 0.88f, h * 0.88f, strokePaint(accent, 0.22f, thinW))
                drawLatinCross(canvas, w * 0.5f, h * 0.38f, m * 0.26f, withAlpha(accent, 0.55f), m * 0.018f)
            }
            BuiltInMotif.ARCHED_MANUSCRIPT -> {
                val rect = RectF(w * 0.12f, h * 0.10f, w * 0.88f, h * 0.90f)
                canvas.drawRoundRect(rect, w * 0.38f, w * 0.38f, strokePaint(accent, 0.38f, mediumW))
                canvas.drawLine(w * 0.22f, h * 0.78f, w * 0.78f, h * 0.78f, strokePaint(accent, 0.25f, thinW))
            }
            BuiltInMotif.FLEUR_CORNER_HALO -> {
                canvas.drawCircle(w * 0.5f, h * 0.45f, m * 0.28f, strokePaint(accent, 0.22f, mediumW))
                canvas.drawCircle(w * 0.5f, h * 0.45f, m * 0.34f, strokePaint(accent, 0.14f, thinW))
                drawCornerDots(canvas, w, h, m * 0.025f, withAlpha(accent, 0.45f))
            }
            BuiltInMotif.GOTHIC_ARCH_VIGNETTE -> {
                val arch = Path().apply {
                    moveTo(w * 0.14f, h * 0.88f)
                    lineTo(w * 0.14f, h * 0.42f)
                    quadTo(w * 0.5f, h * 0.06f, w * 0.86f, h * 0.42f)
                    lineTo(w * 0.86f, h * 0.88f)
                }
                canvas.drawPath(arch, strokePaint(accent, 0.42f, mediumW))
            }
            BuiltInMotif.CHI_RHO_LINEN -> {
                val linePaint = strokePaint(accent, 0.06f, maxOf(1.5f, thinW * 0.6f))
                for (i in 1..6) {
                    val y = h * (i / 7f)
                    canvas.drawLine(0f, y, w, y, linePaint)
                }
                val cx = w * 0.5f
                val cy = h * 0.36f
                val r = m * 0.16f
                canvas.drawCircle(cx, cy, r, strokePaint(accent, 0.28f, thinW))
                val chi = strokePaint(accent, 0.42f, maxOf(2.5f, thinW * 1.1f))
                canvas.drawLine(cx, cy - r * 0.85f, cx, cy + r * 0.85f, chi)
                canvas.drawLine(cx - r * 0.6f, cy - r * 0.4f, cx + r * 0.6f, cy + r * 0.4f, chi)
                canvas.drawLine(cx + r * 0.6f, cy - r * 0.4f, cx - r * 0.6f, cy + r * 0.4f, chi)
            }
            BuiltInMotif.LITURGICAL_RIBBON -> {
                val ribbon = fillPaint(accent, 0.14f)
                canvas.drawRect(w * 0.14f, 0f, w * 0.19f, h, ribbon)
                canvas.drawRect(w * 0.81f, 0f, w * 0.86f, h, ribbon)
                val rule = strokePaint(accent, 0.4f, maxOf(2.5f, thinW))
                canvas.drawLine(w * 0.22f, h * 0.14f, w * 0.78f, h * 0.14f, rule)
                canvas.drawLine(w * 0.22f, h * 0.86f, w * 0.78f, h * 0.86f, rule)
            }
            BuiltInMotif.DAWN_SUNBEAMS -> {
                val sunX = w * 0.5f
                val sunY = h * 0.14f
                canvas.drawCircle(sunX, sunY, m * 0.22f, fillPaint(accent, 0.22f))
                val ray = strokePaint(accent, 0.20f, m * 0.015f)
                listOf(-0.45f, -0.25f, -0.08f, 0.08f, 0.25f, 0.45f).forEach { spread ->
                    canvas.drawLine(sunX, sunY, w * (0.5f + spread), h, ray)
                }
            }
            BuiltInMotif.CONCENTRIC_GLORY -> {
                val cx = w * 0.5f
                val cy = h * 0.42f
                listOf(0.14f, 0.26f, 0.38f, 0.50f).forEachIndexed { idx, factor ->
                    canvas.drawCircle(cx, cy, m * factor, strokePaint(accent, 0.24f - idx * 0.04f, thinW))
                }
            }
            BuiltInMotif.CELESTIAL_SHAFTS -> {
                val shaftPaint = fillPaint(accent, 0.13f)
                listOf(0.15f, 0.38f, 0.62f).forEach { startX ->
                    val shaft = Path().apply {
                        moveTo(w * startX, 0f)
                        lineTo(w * (startX + 0.12f), 0f)
                        lineTo(w * (startX + 0.38f), h)
                        lineTo(w * (startX + 0.22f), h)
                        close()
                    }
                    canvas.drawPath(shaft, shaftPaint)
                }
            }
            BuiltInMotif.GOLDEN_HORIZON_BLOOM -> {
                canvas.drawCircle(w * 0.5f, h * 0.62f, m * 0.36f, fillPaint(Color.WHITE, 0.24f))
                canvas.drawLine(w * 0.1f, h * 0.66f, w * 0.9f, h * 0.66f, strokePaint(accent, 0.32f, thinW))
            }
            BuiltInMotif.STARLIGHT_VIGIL -> {
                val stars = listOf(0.18f to 0.22f, 0.78f to 0.18f, 0.34f to 0.35f, 0.66f to 0.42f, 0.22f to 0.68f, 0.82f to 0.74f)
                stars.forEachIndexed { idx, (sx, sy) ->
                    canvas.drawCircle(
                        w * sx,
                        h * sy,
                        m * (0.012f + (idx % 3) * 0.005f),
                        fillPaint(accent, if (idx % 2 == 0) 0.7f else 0.4f)
                    )
                }
                canvas.drawCircle(w * 0.5f, h * 0.28f, m * 0.22f, strokePaint(accent, 0.18f, thinW))
            }
            BuiltInMotif.ASCENDING_RAYS -> {
                val bx = w * 0.5f
                val by = h * 0.92f
                val ray = strokePaint(accent, 0.18f, maxOf(2.5f, thinW))
                listOf(-0.4f, -0.2f, 0f, 0.2f, 0.4f).forEach { spread ->
                    canvas.drawLine(bx, by, w * (0.5f + spread), h * 0.08f, ray)
                }
            }
            BuiltInMotif.OLIVE_BRANCH -> {
                val stem = Path().apply {
                    moveTo(w * 0.18f, h * 0.85f)
                    quadTo(w * 0.42f, h * 0.46f, w * 0.76f, h * 0.18f)
                }
                canvas.drawPath(stem, strokePaint(accent, 0.48f, mediumW))
                val leafPaint = strokePaint(accent, 0.36f, thinW)
                listOf(0.32f to 0.64f, 0.46f to 0.46f, 0.60f to 0.30f).forEach { (lx, ly) ->
                    canvas.drawOval(w * lx, h * ly, w * lx + m * 0.14f, h * ly + m * 0.07f, leafPaint)
                }
            }
            BuiltInMotif.CURVED_LILY -> {
                val stem = Path().apply {
                    moveTo(w * 0.5f, h * 0.88f)
                    quadTo(w * 0.46f, h * 0.58f, w * 0.52f, h * 0.34f)
                }
                canvas.drawPath(stem, strokePaint(accent, 0.45f, mediumW))
                val petal = strokePaint(accent, 0.35f, thinW)
                canvas.drawOval(w * 0.38f, h * 0.22f, w * 0.38f + m * 0.14f, h * 0.22f + m * 0.20f, petal)
                canvas.drawOval(w * 0.50f, h * 0.22f, w * 0.50f + m * 0.14f, h * 0.22f + m * 0.20f, petal)
            }
            BuiltInMotif.ROSETTE_CORNER -> {
                val outer = strokePaint(accent, 0.24f, thinW)
                val inner = strokePaint(accent, 0.18f, thinW)
                canvas.drawCircle(w * 0.16f, h * 0.16f, m * 0.18f, outer)
                canvas.drawCircle(w * 0.16f, h * 0.16f, m * 0.11f, inner)
                canvas.drawCircle(w * 0.84f, h * 0.84f, m * 0.18f, outer)
                canvas.drawCircle(w * 0.84f, h * 0.84f, m * 0.11f, inner)
            }
            BuiltInMotif.WHEAT_HARVEST -> {
                val stem = strokePaint(accent, 0.36f, thinW)
                val grain = fillPaint(accent, 0.30f)
                listOf(0.28f, 0.48f, 0.68f).forEachIndexed { idx, xPos ->
                    canvas.drawLine(w * xPos, h * 0.88f, w * (xPos + 0.04f), h * (0.30f + idx * 0.06f), stem)
                    val gx = w * xPos
                    val gy = h * (0.28f + idx * 0.06f)
                    canvas.drawOval(gx - m * 0.015f, gy, gx + m * 0.015f, gy + m * 0.055f, grain)
                }
            }
            BuiltInMotif.VINEYARD_TENDRIL -> {
                val vine = Path().apply {
                    moveTo(0f, h * 0.26f)
                    cubicTo(w * 0.35f, h * 0.12f, w * 0.65f, h * 0.42f, w, h * 0.22f)
                }
                canvas.drawPath(vine, strokePaint(accent, 0.42f, mediumW))
                val tendril = strokePaint(accent, 0.26f, thinW)
                canvas.drawCircle(w * 0.32f, h * 0.22f, m * 0.045f, tendril)
                canvas.drawCircle(w * 0.68f, h * 0.30f, m * 0.045f, tendril)
            }
            BuiltInMotif.LAVENDER_SPRIGS -> {
                val stem = strokePaint(accent, 0.36f, thinW)
                val bud = fillPaint(accent, 0.34f)
                listOf(0.22f, 0.78f).forEach { sx ->
                    canvas.drawLine(w * sx, h * 0.82f, w * sx, h * 0.24f, stem)
                    for (step in 0..4) {
                        canvas.drawCircle(w * sx, h * (0.26f + step * 0.07f), m * 0.022f, bud)
                    }
                }
            }
            BuiltInMotif.NOCTURNE_HAIRLINE_CROSS -> {
                canvas.drawRect(w * 0.1f, h * 0.1f, w * 0.9f, h * 0.9f, strokePaint(accent, 0.34f, thinW))
                drawLatinCross(canvas, w * 0.5f, h * 0.42f, m * 0.3f, withAlpha(accent, 0.56f), m * 0.016f)
            }
            BuiltInMotif.ARCHITECTURAL_FLUTES -> {
                val flute = strokePaint(accent, 0.12f, thinW)
                for (i in 1..7) {
                    val x = w * (i / 8f)
                    canvas.drawLine(x, h * 0.08f, x, h * 0.92f, flute)
                }
                canvas.drawLine(w * 0.15f, h * 0.16f, w * 0.85f, h * 0.16f, strokePaint(accent, 0.45f, mediumW))
            }
            BuiltInMotif.QUATREFOIL_MEDALLION -> {
                val cx = w * 0.5f
                val cy = h * 0.46f
                val r = m * 0.14f
                val p = strokePaint(accent, 0.34f, thinW)
                canvas.drawCircle(cx, cy - r * 0.7f, r, p)
                canvas.drawCircle(cx, cy + r * 0.7f, r, p)
                canvas.drawCircle(cx - r * 0.7f, cy, r, p)
                canvas.drawCircle(cx + r * 0.7f, cy, r, p)
            }
            BuiltInMotif.BRASS_INNER_RULE -> {
                val rect = RectF(w * 0.11f, h * 0.11f, w * 0.89f, h * 0.89f)
                canvas.drawRoundRect(rect, m * 0.02f, m * 0.02f, strokePaint(accent, 0.44f, mediumW))
                canvas.drawLine(w * 0.25f, h * 0.5f, w * 0.75f, h * 0.5f, strokePaint(accent, 0.25f, thinW))
            }
            BuiltInMotif.BRONZE_BRACKETS -> {
                val b = m * 0.14f
                val p = w * 0.12f
                val q = h * 0.12f
                val br = strokePaint(accent, 0.5f, mediumW)
                canvas.drawLine(p, q, p + b, q, br)
                canvas.drawLine(p, q, p, q + b, br)
                canvas.drawLine(w - p, h - q, w - p - b, h - q, br)
                canvas.drawLine(w - p, h - q, w - p, h - q - b, br)
            }
            BuiltInMotif.SAPPHIRE_ARCH -> {
                val rect = RectF(w * 0.16f, h * 0.12f, w * 0.84f, h * 0.88f)
                canvas.drawRoundRect(rect, w * 0.34f, w * 0.34f, strokePaint(accent, 0.44f, thinW))
                canvas.drawCircle(w * 0.5f, h * 0.22f, m * 0.025f, fillPaint(accent, 0.4f))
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
                canvas.drawPath(ridge, fillPaint(secondary, 0.55f))
                canvas.drawLine(w * 0.12f, h * 0.82f, w * 0.88f, h * 0.82f, strokePaint(accent, 0.35f, thinW))
            }
            BuiltInMotif.DESERT_DUNES -> {
                val dune = Path().apply {
                    moveTo(0f, h * 0.68f)
                    quadTo(w * 0.4f, h * 0.52f, w, h * 0.74f)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                canvas.drawCircle(w * 0.72f, h * 0.26f, m * 0.13f, fillPaint(accent, 0.42f))
                canvas.drawPath(dune, fillPaint(secondary, 0.45f))
            }
            BuiltInMotif.WATER_RIPPLES -> {
                val ripple = strokePaint(accent, 0.28f, thinW)
                canvas.drawLine(0f, h * 0.48f, w, h * 0.48f, ripple)
                listOf(0.58f, 0.68f, 0.78f).forEachIndexed { idx, y ->
                    val inset = w * (0.18f + idx * 0.08f)
                    canvas.drawLine(inset, h * y, w - inset, h * y, ripple)
                }
            }
            BuiltInMotif.EVERGREEN_VALLEY -> {
                val hill = Path().apply {
                    moveTo(0f, h * 0.62f)
                    lineTo(w * 0.45f, h * 0.76f)
                    lineTo(w, h * 0.58f)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                canvas.drawPath(hill, fillPaint(primary, 0.55f))
                canvas.drawCircle(w * 0.5f, h * 0.28f, m * 0.16f, fillPaint(accent, 0.22f))
            }
            BuiltInMotif.ROLLING_HILLS -> {
                val hills = Path().apply {
                    moveTo(0f, h * 0.65f)
                    cubicTo(w * 0.3f, h * 0.52f, w * 0.65f, h * 0.78f, w, h * 0.60f)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                canvas.drawPath(hills, fillPaint(secondary, 0.52f))
            }
            BuiltInMotif.COASTAL_WAVES -> {
                canvas.drawCircle(w * 0.5f, h * 0.34f, m * 0.14f, fillPaint(accent, 0.46f))
                val wavePaint = strokePaint(accent, 0.36f, thinW)
                listOf(0.58f, 0.70f, 0.82f).forEach { y ->
                    val wave = Path().apply {
                        moveTo(0f, h * y)
                        quadTo(w * 0.25f, h * (y - 0.04f), w * 0.5f, h * y)
                        quadTo(w * 0.75f, h * (y + 0.04f), w, h * y)
                    }
                    canvas.drawPath(wave, wavePaint)
                }
            }
            BuiltInMotif.STAINED_ROSE_WINDOW -> {
                val cx = w * 0.5f
                val cy = h * 0.44f
                val r = m * 0.28f
                canvas.drawCircle(cx, cy, r, strokePaint(accent, 0.42f, mediumW))
                canvas.drawCircle(cx, cy, r * 0.55f, strokePaint(accent, 0.26f, thinW))
                val spoke = strokePaint(accent, 0.32f, thinW)
                for (angleDeg in 0 until 360 step 45) {
                    val rad = Math.toRadians(angleDeg.toDouble())
                    canvas.drawLine(
                        cx,
                        cy,
                        (cx + r * cos(rad)).toFloat(),
                        (cy + r * sin(rad)).toFloat(),
                        spoke
                    )
                }
            }
            BuiltInMotif.CLOISTER_ARCHES -> {
                val archW = w * 0.24f
                val archPaint = strokePaint(accent, 0.34f, thinW)
                listOf(0.11f, 0.38f, 0.65f).forEach { startX ->
                    val rect = RectF(w * startX, h * 0.28f, w * startX + archW, h * 0.84f)
                    canvas.drawRoundRect(rect, archW / 2f, archW / 2f, archPaint)
                }
            }
            BuiltInMotif.BYZANTINE_HALO -> {
                val cx = w * 0.5f
                val cy = h * 0.38f
                canvas.drawCircle(cx, cy, m * 0.22f, strokePaint(accent, 0.48f, mediumW))
                drawLatinCross(canvas, cx, cy, m * 0.26f, withAlpha(accent, 0.38f), m * 0.015f)
                drawCornerDots(canvas, w, h, m * 0.03f, withAlpha(accent, 0.45f))
            }
            BuiltInMotif.GOTHIC_LANCET -> {
                val lancetPaint = strokePaint(accent, 0.35f, thinW)
                listOf(0.22f, 0.56f).forEach { x ->
                    val lancet = Path().apply {
                        moveTo(w * x, h * 0.85f)
                        lineTo(w * x, h * 0.38f)
                        quadTo(w * (x + 0.11f), h * 0.14f, w * (x + 0.22f), h * 0.38f)
                        lineTo(w * (x + 0.22f), h * 0.85f)
                        close()
                    }
                    canvas.drawPath(lancet, lancetPaint)
                }
            }
            BuiltInMotif.ILLUMINATED_FOLIO -> {
                canvas.drawRect(w * 0.07f, h * 0.07f, w * 0.93f, h * 0.93f, strokePaint(accent, 0.28f, mediumW))
                canvas.drawRect(w * 0.14f, h * 0.14f, w * 0.86f, h * 0.86f, strokePaint(accent, 0.18f, thinW))
                drawCornerDots(canvas, w, h, m * 0.035f, withAlpha(accent, 0.52f))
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
                canvas.drawPath(diamond, strokePaint(accent, 0.38f, mediumW))
                canvas.drawCircle(cx, cy, m * 0.12f, strokePaint(accent, 0.28f, thinW))
            }
        }
    }

    private fun drawLatinCross(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        height: Float,
        argb: Int,
        strokeWidth: Float
    ) {
        val top = centerY - height * 0.45f
        val bottom = centerY + height * 0.55f
        val barY = centerY - height * 0.12f
        val halfArm = height * 0.32f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = argb
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(centerX, top, centerX, bottom, paint)
        canvas.drawLine(centerX - halfArm, barY, centerX + halfArm, barY, paint)
    }

    private fun drawCornerDots(
        canvas: Canvas,
        w: Float,
        h: Float,
        radius: Float,
        argb: Int
    ) {
        val insetX = w * 0.14f
        val insetY = h * 0.14f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = argb
            style = Paint.Style.FILL
        }
        canvas.drawCircle(insetX, insetY, radius, paint)
        canvas.drawCircle(w - insetX, insetY, radius, paint)
        canvas.drawCircle(insetX, h - insetY, radius, paint)
        canvas.drawCircle(w - insetX, h - insetY, radius, paint)
    }
}
