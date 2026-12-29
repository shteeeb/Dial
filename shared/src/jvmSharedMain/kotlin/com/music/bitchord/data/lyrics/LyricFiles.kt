package com.music.bitchord.data.lyrics

import java.io.File

/**
 * A lyric file beside a sound file: the same name, ending `.lrc` (issue 237).
 * A download writes one, and a local file plays with the one it has.
 */
object LyricFiles {

    /** Far past any real lyric sheet: a bigger file is something else. */
    const val MAX_BYTES = 1L shl 20

    fun nameFor(audioName: String): String = stemOf(audioName) + ".lrc"

    /** [name] without its extension, which is what the two files share. */
    fun stemOf(name: String): String = name.substringBeforeLast('.').ifEmpty { name }

    /** The lyrics in the file beside [audio], or null when there is none with timed lines. */
    fun beside(audio: File): String? {
        // An offline package's playlist has its lyrics.lrc, read where the package is.
        if (audio.name.endsWith(".m3u8", ignoreCase = true)) return null
        val file = File(audio.parentFile ?: return null, nameFor(audio.name))
        if (!file.isFile || file.length() !in 1L..MAX_BYTES) return null
        return runCatching { timedText(file.readBytes()) }.getOrNull()
    }

    /** [bytes] as LRC text, or null where it has no line with both a time and words. */
    fun timedText(bytes: ByteArray): String? =
        tidy(decode(bytes)).takeIf { text -> LrcLib.parseLrc(text).any { it.text.isNotBlank() } }

    private fun decode(bytes: ByteArray): String {
        fun starts(vararg mark: Int) =
            bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }
        return when {
            starts(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            starts(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            starts(0xEF, 0xBB, 0xBF) -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            else -> String(bytes, Charsets.UTF_8)
        }
    }

    /**
     * Files from elsewhere often give a repeated line all its times at once, or
     * leave the hundredths off. Each time gets a line of its own, in full.
     */
    private fun tidy(text: String): String = text.lineSequence().flatMap { line ->
        val stamps = mutableListOf<String>()
        var rest = line.trimStart()
        while (true) {
            val match = LEADING_STAMP.find(rest) ?: break
            val (minutes, seconds, fraction) = match.destructured
            stamps += "[$minutes:$seconds.${fraction.padEnd(2, '0')}]"
            rest = rest.substring(match.range.last + 1)
        }
        if (stamps.isEmpty()) sequenceOf(line) else stamps.asSequence().map { it + rest }
    }.joinToString("\n")

    private val LEADING_STAMP = Regex("""^\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
}
