package com.catholicstudio.bibleverseposter.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

enum class ThemePreviewMotif {
    ARCH_GOLD,
    SUNBEAM,
    BOTANICAL,
    NOCTURNE_CROSS,
    HORIZON,
    STAINED_ARCH
}

@Composable
fun ThemePreviewArtwork(
    gradientColors: List<Color>,
    accentColor: Color,
    motif: ThemePreviewMotif,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.background(Brush.linearGradient(gradientColors))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = 2.5f)
            val subtleColor = accentColor.copy(alpha = 0.42f)

            when (motif) {
                ThemePreviewMotif.ARCH_GOLD -> {
                    val inset = w * 0.14f
                    drawRoundRect(
                        color = subtleColor,
                        topLeft = Offset(inset, h * 0.14f),
                        size = Size(w - inset * 2f, h * 0.72f),
                        cornerRadius = CornerRadius(w * 0.25f, w * 0.25f),
                        style = stroke
                    )
                    drawLine(
                        color = subtleColor,
                        start = Offset(w * 0.5f, h * 0.28f),
                        end = Offset(w * 0.5f, h * 0.56f),
                        strokeWidth = 3f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = subtleColor,
                        start = Offset(w * 0.41f, h * 0.38f),
                        end = Offset(w * 0.59f, h * 0.38f),
                        strokeWidth = 3f,
                        cap = StrokeCap.Round
                    )
                }

                ThemePreviewMotif.SUNBEAM -> {
                    val origin = Offset(w * 0.5f, h * 0.15f)
                    drawCircle(
                        color = accentColor.copy(alpha = 0.24f),
                        radius = w * 0.22f,
                        center = origin
                    )
                    listOf(-0.35f, -0.15f, 0.15f, 0.35f).forEach { spread ->
                        drawLine(
                            color = accentColor.copy(alpha = 0.25f),
                            start = origin,
                            end = Offset(w * (0.5f + spread), h * 0.92f),
                            strokeWidth = 2f
                        )
                    }
                }

                ThemePreviewMotif.BOTANICAL -> {
                    val stemPath = Path().apply {
                        moveTo(w * 0.25f, h * 0.85f)
                        quadraticTo(w * 0.38f, h * 0.48f, w * 0.68f, h * 0.2f)
                    }
                    drawPath(stemPath, color = subtleColor, style = stroke)
                    drawOval(
                        color = subtleColor,
                        topLeft = Offset(w * 0.34f, h * 0.45f),
                        size = Size(w * 0.16f, h * 0.08f),
                        style = stroke
                    )
                    drawOval(
                        color = subtleColor,
                        topLeft = Offset(w * 0.48f, h * 0.28f),
                        size = Size(w * 0.15f, h * 0.08f),
                        style = stroke
                    )
                }

                ThemePreviewMotif.NOCTURNE_CROSS -> {
                    drawRect(
                        color = accentColor.copy(alpha = 0.3f),
                        topLeft = Offset(w * 0.12f, h * 0.12f),
                        size = Size(w * 0.76f, h * 0.76f),
                        style = stroke
                    )
                    drawLine(
                        color = accentColor.copy(alpha = 0.55f),
                        start = Offset(w * 0.5f, h * 0.26f),
                        end = Offset(w * 0.5f, h * 0.68f),
                        strokeWidth = 3.2f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = accentColor.copy(alpha = 0.55f),
                        start = Offset(w * 0.38f, h * 0.40f),
                        end = Offset(w * 0.62f, h * 0.40f),
                        strokeWidth = 3.2f,
                        cap = StrokeCap.Round
                    )
                }

                ThemePreviewMotif.HORIZON -> {
                    val ridge = Path().apply {
                        moveTo(0f, h * 0.72f)
                        lineTo(w * 0.3f, h * 0.48f)
                        lineTo(w * 0.55f, h * 0.64f)
                        lineTo(w * 0.78f, h * 0.42f)
                        lineTo(w, h * 0.68f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                    drawPath(ridge, color = accentColor.copy(alpha = 0.24f))
                    drawLine(
                        color = subtleColor,
                        start = Offset(w * 0.15f, h * 0.82f),
                        end = Offset(w * 0.85f, h * 0.82f),
                        strokeWidth = 2f
                    )
                }

                ThemePreviewMotif.STAINED_ARCH -> {
                    drawCircle(
                        color = subtleColor,
                        radius = minOf(w, h) * 0.26f,
                        center = Offset(w * 0.5f, h * 0.44f),
                        style = stroke
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = 0.22f),
                        radius = minOf(w, h) * 0.14f,
                        center = Offset(w * 0.5f, h * 0.44f),
                        style = stroke
                    )
                    drawLine(
                        color = subtleColor,
                        start = Offset(w * 0.24f, h * 0.84f),
                        end = Offset(w * 0.76f, h * 0.84f),
                        strokeWidth = 2f
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyArchiveIllustration(
    modifier: Modifier = Modifier
) {
    val frameColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
    val fillTint = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    val goldColor = MaterialTheme.colorScheme.tertiary

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        drawRoundRect(
            color = fillTint,
            topLeft = Offset(w * 0.14f, h * 0.08f),
            size = Size(w * 0.72f, h * 0.84f),
            cornerRadius = CornerRadius(24f, 24f)
        )
        drawRoundRect(
            color = frameColor,
            topLeft = Offset(w * 0.14f, h * 0.08f),
            size = Size(w * 0.72f, h * 0.84f),
            cornerRadius = CornerRadius(24f, 24f),
            style = Stroke(width = 3f)
        )
        drawRoundRect(
            color = goldColor.copy(alpha = 0.55f),
            topLeft = Offset(w * 0.22f, h * 0.16f),
            size = Size(w * 0.56f, h * 0.68f),
            cornerRadius = CornerRadius(14f, 14f),
            style = Stroke(width = 2f)
        )
        // Subtle sacred cross inside the miniature poster frame
        drawLine(
            color = goldColor,
            start = Offset(w * 0.5f, h * 0.27f),
            end = Offset(w * 0.5f, h * 0.47f),
            strokeWidth = 3.5f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = goldColor,
            start = Offset(w * 0.41f, h * 0.34f),
            end = Offset(w * 0.59f, h * 0.34f),
            strokeWidth = 3.5f,
            cap = StrokeCap.Round
        )
        // Decorative verse lines
        drawLine(
            color = frameColor,
            start = Offset(w * 0.31f, h * 0.58f),
            end = Offset(w * 0.69f, h * 0.58f),
            strokeWidth = 3f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = frameColor,
            start = Offset(w * 0.36f, h * 0.68f),
            end = Offset(w * 0.64f, h * 0.68f),
            strokeWidth = 3f,
            cap = StrokeCap.Round
        )
    }
}
