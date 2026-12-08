package com.catholicstudio.bibleverseposter.ui.components

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.res.ResourcesCompat
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterTextAlign
import com.example.R

object PosterFontMapper {

    private val playfairDisplay = FontFamily(
        Font(R.font.playfair_display, FontWeight.Normal, FontStyle.Normal)
    )
    private val cinzel = FontFamily(
        Font(R.font.cinzel, FontWeight.Normal, FontStyle.Normal)
    )
    private val cormorantGaramond = FontFamily(
        Font(R.font.cormorant_garamond, FontWeight.Normal, FontStyle.Normal)
    )
    private val lora = FontFamily(
        Font(R.font.lora, FontWeight.Normal, FontStyle.Normal)
    )
    private val plusJakartaSans = FontFamily(
        Font(R.font.plus_jakarta_sans, FontWeight.Normal, FontStyle.Normal)
    )
    private val montserrat = FontFamily(
        Font(R.font.montserrat, FontWeight.Normal, FontStyle.Normal)
    )

    fun fontResourceId(fontFamily: PosterFontFamily): Int {
        return when (fontFamily) {
            PosterFontFamily.PLAYFAIR_DISPLAY -> R.font.playfair_display
            PosterFontFamily.CINZEL -> R.font.cinzel
            PosterFontFamily.CORMORANT_GARAMOND -> R.font.cormorant_garamond
            PosterFontFamily.LORA -> R.font.lora
            PosterFontFamily.PLUS_JAKARTA_SANS -> R.font.plus_jakarta_sans
            PosterFontFamily.MONTSERRAT -> R.font.montserrat
        }
    }

    fun toComposeFontFamily(fontFamily: PosterFontFamily): FontFamily {
        return when (fontFamily) {
            PosterFontFamily.PLAYFAIR_DISPLAY -> playfairDisplay
            PosterFontFamily.CINZEL -> cinzel
            PosterFontFamily.CORMORANT_GARAMOND -> cormorantGaramond
            PosterFontFamily.LORA -> lora
            PosterFontFamily.PLUS_JAKARTA_SANS -> plusJakartaSans
            PosterFontFamily.MONTSERRAT -> montserrat
        }
    }

    fun toAndroidTypeface(
        context: Context,
        fontFamily: PosterFontFamily,
        isBold: Boolean,
        isItalic: Boolean
    ): Typeface {
        val base = runCatching {
            ResourcesCompat.getFont(context, fontResourceId(fontFamily))
        }.getOrNull() ?: if (fontFamily.isSerif) Typeface.SERIF else Typeface.SANS_SERIF

        val style = when {
            isBold && isItalic -> Typeface.BOLD_ITALIC
            isBold -> Typeface.BOLD
            isItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return Typeface.create(base, style)
    }

    fun toComposeTextAlign(align: PosterTextAlign): TextAlign {
        return when (align) {
            PosterTextAlign.LEFT -> TextAlign.Start
            PosterTextAlign.CENTER -> TextAlign.Center
            PosterTextAlign.RIGHT -> TextAlign.End
        }
    }
}
