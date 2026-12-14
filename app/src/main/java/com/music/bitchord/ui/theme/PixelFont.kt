package com.music.bitchord.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.res.ResourcesCompat
import com.music.bitchord.R
import com.music.bitchord.data.settings.AlloFontSettings
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.PixelBodyFont

/**
 * The pixel faces of [AppFont.PIXEL] and [AppFont.DIAL]. None of them holds
 * every character (none has Hebrew or CJK). So each one is chained in front of the face the
 * listener had before ([fontChain]), which draws whatever the pixel face lacks,
 * one character at a time.
 */
enum class PixelFace(
    private val regular: Int,
    private val bold: Int = regular,
    /** How much of its sp size the face is drawn at (see [LocalTextScale]). */
    val textScale: Float = 1f,
    /** As a header face: how much larger than the header's own size it is set. */
    val headerSize: Float = 1f,
    /** As a header face: the size a smaller title is raised to before [headerSize]. */
    val headerMinSp: Float = 16f,
    /** As a header face: the space added after each letter, in em; less than 0 sets them closer. */
    val headerTracking: Float = 0f,
) {
    /** The Pixel font's headers: Pixelbasel, low in the em, so set larger than the header's own size. */
    HEADER(R.font.pixelbasel, headerSize = 1.25f),

    /**
     * Tiny5 LCD, the face of "DIAL" in the logo, for the Dial font's headers,
     * which are all capitals as the logo is. The file is a copy whose small
     * letters show the capitals (see scripts/make-caps-font.py), so the text
     * itself is not touched. Its capitals are low in the em, so it is set as
     * much larger as the Home title sets "DIAL" beside its own face.
     */
    DIAL(R.font.tiny5_lcd_caps, headerSize = 1.24f, headerMinSp = 13f, headerTracking = -0.025f),

    /** [DIAL] for Turkish, where the capital of "i" keeps its dot. */
    DIAL_TURKISH(R.font.tiny5_lcd_caps_tr, headerSize = 1.24f, headerMinSp = 13f, headerTracking = -0.025f),

    /**
     * Dial Dot 8x8: Dogica Pixel redrawn at 3/4 size with taller lines, under a
     * name of its own as its license asks (see NOTICE.md).
     */
    DOGICA(R.font.pixel_body),
    SILKSCREEN(R.font.silkscreen_regular, R.font.silkscreen_bold, textScale = 0.85f),
    PIXEL_ARIAL(R.font.pixel_arial_regular, R.font.pixel_arial_bold, textScale = 0.72f),

    /**
     * Pixelbasel: narrow and low in the em, so it is drawn larger than its size.
     * The second part is 2 sp more on a line of 14 sp body text.
     */
    PIXELBASEL(R.font.pixelbasel, textScale = 1.2f + 2f / 14f),
    ;

    fun resource(weight: Int): Int = if (weight >= 600) bold else regular
}

/** The face [PixelBodyFont] asks for, or null where the rest of the text is not pixel type. */
val PixelBodyFont.face: PixelFace?
    get() = when (this) {
        PixelBodyFont.OFF -> null
        PixelBodyFont.DOGICA -> PixelFace.DOGICA
        PixelBodyFont.SILKSCREEN -> PixelFace.SILKSCREEN
        PixelBodyFont.PIXEL_ARIAL -> PixelFace.PIXEL_ARIAL
        PixelBodyFont.PIXELBASEL -> PixelFace.PIXELBASEL
    }

/** The face [AppFont] sets its headers in, or null where they are in the same font as the rest. */
val AppFont.headerFace: PixelFace?
    get() = when (this) {
        AppFont.PIXEL -> PixelFace.HEADER
        AppFont.DIAL -> PixelFace.DIAL
        AppFont.CLASSIC, AppFont.ALLO -> null
    }

/** This face as an app set to [language] wants it. */
fun PixelFace.forLanguage(language: String): PixelFace =
    if (this == PixelFace.DIAL && language == "tr") PixelFace.DIAL_TURKISH else this

/** App languages written in letters no pixel face has, so the normal font draws them. */
private val NON_LATIN_LANGUAGES = setOf("he", "iw", "hi", "ja", "ko", "ru", "th", "uk", "zh")

/**
 * How much of its sp size the text is drawn at for [face], in an app set
 * to [language]. The scale is one number for the whole screen, so where the
 * words are ones the normal font draws, it would only shrink them.
 */
fun pixelTextScale(face: PixelFace?, language: String): Float =
    if (face == null || language in NON_LATIN_LANGUAGES) 1f else face.textScale

/** Of those, the ones in Cyrillic, which Tiny5 has of its own. */
private val CYRILLIC_LANGUAGES = setOf("ru", "uk")

/**
 * How much larger than its own size a header is set in [face], in an app set to
 * [language]. Where the words are ones the normal font draws, they are not to
 * be enlarged.
 */
fun pixelHeaderSize(face: PixelFace?, language: String): Float =
    if (face == null || !headerFaceDraws(face, language)) 1f else face.headerSize

/**
 * [PixelFace.headerTracking] in an app set to [language]. Letters the normal
 * font draws keep their own spacing, which in some scripts joins them.
 */
fun pixelHeaderTracking(face: PixelFace?, language: String): Float =
    if (face == null || !headerFaceDraws(face, language)) 0f else face.headerTracking

private fun headerFaceDraws(face: PixelFace, language: String): Boolean =
    language !in NON_LATIN_LANGUAGES || (face == PixelFace.DIAL && language in CYRILLIC_LANGUAGES)

/** The file of the normal face [base] at [weight]: the one variable file of Allo, or SF Pro's for the weight. */
fun baseFontResource(base: AppFont, weight: Int): Int = when {
    base != AppFont.CLASSIC -> R.font.allo_variable
    weight >= 800 -> R.font.sf_pro_display_heavy
    weight >= 700 -> R.font.sf_pro_display_bold
    weight >= 600 -> R.font.sf_pro_display_semibold
    weight >= 500 -> R.font.sf_pro_display_medium
    else -> R.font.sf_pro_display_regular
}

/** The files a character is looked for in, first to last. Android's own fonts come after these. */
fun fontChain(face: PixelFace, base: AppFont, weight: Int): List<Int> =
    listOf(face.resource(weight), baseFontResource(base, weight))

/**
 * [face] with [base] behind it, one entry for each weight the type scale can ask
 * for. Each says it has that weight, so Android never smears pixel type into a
 * fake bold.
 */
fun pixelFamily(face: PixelFace, base: AppFont, allo: AlloFontSettings): FontFamily =
    FontFamily((1..9).map { ChainedFont(face, base, allo, FontWeight(it * 100)) })

@OptIn(ExperimentalTextApi::class)
private data class ChainedFont(
    val face: PixelFace,
    val base: AppFont,
    val allo: AlloFontSettings,
    override val weight: FontWeight,
) : AndroidFont(FontLoadingStrategy.Blocking, ChainedFontLoader, FontVariation.Settings()) {
    override val style: FontStyle = FontStyle.Normal
}

@OptIn(ExperimentalTextApi::class)
private object ChainedFontLoader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont): Typeface? {
        val chained = font as ChainedFont
        // Before Android 10 there is no way to say what comes next, so the
        // missing characters are drawn by Android's own font.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return ResourcesCompat.getFont(context, chained.face.resource(chained.weight.weight))
        }
        return chainedTypeface(context, chained)
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface? = loadBlocking(context, font)

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun chainedTypeface(context: Context, font: ChainedFont): Typeface {
        val weight = font.weight.weight
        val (pixel, normal) = fontChain(font.face, font.base, weight)
        val pixelFont = android.graphics.fonts.Font.Builder(context.resources, pixel)
            .setWeight(weight)
            .build()
        val normalFont = android.graphics.fonts.Font.Builder(context.resources, normal)
            .setWeight(weight)
            .apply {
                if (font.base != AppFont.CLASSIC) {
                    // The same axes the app's own text asks for (see alloFamily).
                    val wght = (weight + font.allo.weight).coerceIn(100, 900)
                    setFontVariationSettings(
                        "'wght' $wght, 'ROND' ${font.allo.roundness}, 'opsz' ${font.allo.opticalSize}",
                    )
                }
            }
            .build()
        return Typeface.CustomFallbackBuilder(android.graphics.fonts.FontFamily.Builder(pixelFont).build())
            .addCustomFallback(android.graphics.fonts.FontFamily.Builder(normalFont).build())
            .setStyle(android.graphics.fonts.FontStyle(weight, android.graphics.fonts.FontStyle.FONT_SLANT_UPRIGHT))
            .build()
    }
}
