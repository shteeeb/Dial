package com.music.bitchord.data.lyrics

import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The `.lrc` beside a sound file (issue 237). */
class LyricFilesTest {
    private val folder = kotlin.io.path.createTempDirectory("lrc").toFile()

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    private fun file(name: String, text: String) = File(folder, name).apply { writeText(text) }

    private fun read(audio: String) = LyricFiles.beside(File(folder, audio))

    @Test
    fun theFileOfTheSameNameIsTheSongs() {
        file("Artist - Song.lrc", "[00:12.00]a line")
        assertEquals("[00:12.00]a line", read("Artist - Song.flac"))
        assertNull(read("Artist - Other.flac"))
    }

    @Test
    fun aFileWithNoTimedWordsIsNotUsed() {
        file("plain.lrc", "just the words\nwith no times")
        file("empty.lrc", "[ar:Someone]\n[00:01.00]")
        assertNull(read("plain.mp3"))
        assertNull(read("empty.mp3"))
    }

    @Test
    fun aPackagePlaylistKeepsItsOwnSidecar() {
        file("playlist.lrc", "[00:12.00]not this one")
        assertNull(read("playlist.m3u8"))
    }

    @Test
    fun byteOrderMarksAreRead() {
        File(folder, "a.lrc").writeBytes("﻿[00:01.00]first".toByteArray(Charsets.UTF_8))
        File(folder, "b.lrc").writeBytes("﻿[00:01.00]first".toByteArray(Charsets.UTF_16LE))
        assertEquals("[00:01.00]first", read("a.mp3"))
        assertEquals("[00:01.00]first", read("b.mp3"))
    }

    @Test
    fun aLineWithSeveralTimesComesAtEach() {
        file("c.lrc", "[00:30.00][00:10.00]chorus\n[00:20]verse")
        val lines = LrcLib.parseLrc(assertNotNull(read("c.ogg"))).filter { it.text.isNotBlank() }
        assertEquals(listOf("chorus", "verse", "chorus"), lines.map { it.text })
        assertEquals(listOf(10_000L, 20_000L, 30_000L), lines.map { it.timeMs })
    }

    @Test
    fun wordTimesSurvive() {
        val text = "[00:12.00]<00:12.00>word <00:12.50>timed"
        file("d.lrc", text)
        assertEquals(text, read("d.m4a"))
    }
}
