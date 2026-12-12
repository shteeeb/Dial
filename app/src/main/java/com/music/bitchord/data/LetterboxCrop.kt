package com.music.bitchord.data

import android.graphics.Bitmap
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation

/**
 * Cuts the black bars off YouTube's video thumbnails.
 *
 * A video's artwork (an upload, or a song YouTube only has as a video) comes
 * from i.ytimg.com as a 4:3 frame with the 16:9 picture letterboxed inside it.
 * Cropped square for a card, the bars stayed in: a strip of picture between
 * two black bands. With them trimmed, the card's crop fills it with picture.
 */
class LetterboxCrop : Transformation() {
    override val cacheKey: String = "letterbox-crop-1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        // One row or one column at a time, each with one read into a buffer
        // made once, in place of one getPixel call for each sampled pixel.
        val line = IntArray(maxOf(w, h))
        val crop = letterboxBounds(
            w,
            h,
            readRow = { row -> input.getPixels(line, 0, w, 0, row, w, 1); line },
            readColumn = { column -> input.getPixels(line, 0, 1, column, 0, 1, h); line },
        ) ?: return input
        return Bitmap.createBitmap(input, crop[0], crop[1], crop[2], crop[3])
    }

    /** Puts [LetterboxCrop] on every YouTube video thumbnail the app loads, while Crop thumbnails is on. */
    class Install : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val request = chain.request
            val url = request.data.toString()
            if (!isVideoThumbnail(url)) return chain.proceed()
            // Settings › Layout › Crop thumbnails. Always, for a video playing
            // as audio only: its thumbnail is that track's album art, and the
            // player's square crop of a letterboxed frame would keep the bars.
            if (!com.music.bitchord.data.settings.CustomizationSettings.cropThumbnails.value &&
                videoIdOf(url)?.let { it in AudioOnlyVideos } != true
            ) return chain.proceed()
            // Already put on by VideoThumbnailUpgrade, for a 4:3 file.
            if (request.transformations.any { it is LetterboxCrop }) return chain.proceed()
            return chain.withRequest(
                request.newBuilder().transformations(request.transformations + LetterboxCrop()).build(),
            ).proceed()
        }
    }

    companion object {
        /** How dark a pixel must be, per channel, to count as part of a bar (JPEG noise included). */
        private const val BAR_LEVEL = 18

        /**
         * Where the picture is in a [w] by [h] frame with black bars: left, top,
         * width and height; or null when there is nothing worth trimming.
         * [readRow] and [readColumn] give the pixels of one row or column (ARGB),
         * from index 0. Only every 24th pixel along a line is looked at.
         */
        internal fun letterboxBounds(
            w: Int,
            h: Int,
            readRow: (Int) -> IntArray,
            readColumn: (Int) -> IntArray,
        ): IntArray? {
            if (w < 16 || h < 16) return null
            var top = 0
            while (top < h / 3 && isBar(readRow(top), w)) top++
            var bottom = h - 1
            while (bottom > h * 2 / 3 && isBar(readRow(bottom), w)) bottom--
            var left = 0
            while (left < w / 3 && isBar(readColumn(left), h)) left++
            var right = w - 1
            while (right > w * 2 / 3 && isBar(readColumn(right), h)) right--
            val cropW = right - left + 1
            val cropH = bottom - top + 1
            // Nothing worth trimming: a frame that is only a pixel or two dark at
            // its edge is just a dark picture.
            if (cropW >= w - 4 && cropH >= h - 4) return null
            return intArrayOf(left, top, cropW, cropH)
        }

        /** Whether the first [length] pixels of one row (or column) are all near-black, at every 24th pixel. */
        private fun isBar(pixels: IntArray, length: Int): Boolean {
            val step = (length / 24).coerceAtLeast(1)
            var i = 0
            while (i < length) {
                val pixel = pixels[i]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                if (r > BAR_LEVEL || g > BAR_LEVEL || b > BAR_LEVEL) return false
                i += step
            }
            return true
        }

        fun isVideoThumbnail(url: String): Boolean =
            url.contains("i.ytimg.com/vi") || url.contains("img.youtube.com/vi")

        /** The video a thumbnail URL belongs to: `…/vi/<id>/…` (or `vi_webp`). */
        private fun videoIdOf(url: String): String? =
            VIDEO_ID.find(url)?.groupValues?.get(1)

        /** Made once: [videoIdOf] is asked for every video thumbnail the app loads. */
        private val VIDEO_ID = Regex("/vi(?:_webp)?/([A-Za-z0-9_-]{11})/")
    }
}
