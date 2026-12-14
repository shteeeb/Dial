package com.music.bitchord

import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.QueueBuilder
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [QueueBuilder.RecordingIndex] must give the same answers as asking
 * [QueueBuilder.isSameRecording] of every song, which is what AutoPlay did
 * before. The timing part writes the 50, 500 and 1,000 song numbers to
 * build/perf/queue-builder.txt; it asserts nothing about speed.
 */
class QueueBuilderIndexTest {

    private val titles = listOf(
        "Kesariya", "Kesariya (From \"Brahmastra\")", "Kesariya | Official Video", "Sajni", "Sajni [Lyrical]",
        "Dildaara (Stand By Me)", "Dildara", "Tum Hi Ho", "Tum Hi Ho (Official Audio)", "!!!", "", "Ghost",
        "Ghost (Remix)", "Ghost - Live", "One", "Two", "Ocean Eyes", "Ocean Eyes (Lyric Video)",
    )
    private val artists = listOf(
        "Arijit Singh", "Arijit Singh - Topic", "Pritam, Arijit Singh & Shilpa Rao", "Shilpa Rao, Arijit Singh, & Pritam",
        "Billie Eilish", "Justin Bieber", "Vishal-Shekhar", "", "Pritam feat. Arijit Singh", "Odesza x Golden Features",
    )

    private fun randomSong(r: Random, i: Int) = Song(
        videoId = "id${r.nextInt(0, 400)}",
        title = titles[r.nextInt(titles.size)] + if (r.nextInt(4) == 0) " $i" else "",
        artist = artists[r.nextInt(artists.size)],
        thumbnailUrl = null,
    )

    @Test
    fun `the index answers as isSameRecording asked of every song`() {
        val r = Random(7)
        repeat(40) { round ->
            val queued = List(r.nextInt(0, 120)) { randomSong(r, it) }
            val index = QueueBuilder.RecordingIndex(queued)
            repeat(80) {
                val candidate = randomSong(r, round * 1000 + it)
                assertEquals(
                    "$candidate against ${queued.size} songs",
                    queued.any { q -> QueueBuilder.isSameRecording(q, candidate) },
                    candidate in index,
                )
            }
        }
    }

    @Test
    fun `extend gives the same songs as the scan it replaces`() {
        val r = Random(11)
        repeat(60) {
            val existing = List(r.nextInt(0, 80)) { i -> randomSong(r, i) }
            val candidates = List(r.nextInt(0, 60)) { i -> randomSong(r, 10_000 + i).copy(isVideo = r.nextInt(5) == 0) }
            val limit = r.nextInt(1, 40)
            val preferVideos = r.nextBoolean()
            assertEquals(
                referenceExtend(existing, candidates, limit, preferVideos).map { it.videoId to it.title },
                QueueBuilder.extend(existing, candidates, limit, preferVideos).map { it.videoId to it.title },
            )
        }
    }

    @Test
    fun `timing for 50, 500 and 1000 queued songs`() {
        val r = Random(3)
        val lines = mutableListOf("queue\tbefore_extend_ms\tafter_extend_ms\tbefore_filter_ms\tafter_filter_ms")
        for (size in listOf(50, 500, 1000)) {
            // Distinct songs, as a real queue holds: ids and titles both differ.
            val queued = List(size) { Song("q$it", "Song number $it (Official Video)", "Artist ${it % 37}", null) }
            val batch = List(50) { Song("c$it", "Candidate $it", "Other ${it % 11}", null) }
            val resolved = batch.take(25)
            fun time(block: () -> Unit): Double {
                repeat(3) { block() } // warm-up
                val runs = 7
                val t = System.nanoTime()
                repeat(runs) { block() }
                return (System.nanoTime() - t) / 1e6 / runs
            }
            val beforeExtend = time { referenceExtend(queued, batch, 50, false) }
            val afterExtend = time { QueueBuilder.extend(queued, batch, 50) }
            val beforeFilter = time { resolved.filterNot { s -> queued.any { QueueBuilder.isSameRecording(it, s) } } }
            val afterFilter = time {
                val index = QueueBuilder.RecordingIndex(queued)
                resolved.filterNot { it in index }
            }
            lines += "%d\t%.2f\t%.2f\t%.2f\t%.2f".format(size, beforeExtend, afterExtend, beforeFilter, afterFilter)
        }
        File("build/perf").mkdirs()
        File("build/perf/queue-builder.txt").writeText(lines.joinToString("\n") + "\n")
    }

    /** QueueBuilder.extend as it was before the index: a scan of every taken song for each candidate. */
    private fun referenceExtend(existing: List<Song>, candidates: List<Song>, limit: Int, preferVideos: Boolean): List<Song> {
        val taken = existing.toMutableList()
        val perArtist = mutableMapOf<String, Int>()
        val seedArtists = existing.lastOrNull()?.artist?.let(QueueBuilder::artistSet).orEmpty()
        val out = mutableListOf<Song>()
        val songsOnly = candidates.filterNot { it.isVideo }
        val videosOnly = candidates.filter { it.isVideo }
        val ordered = when {
            preferVideos && videosOnly.size >= QueueBuilder.MIN_VIDEO_STATION -> videosOnly
            preferVideos -> candidates
            else -> songsOnly.ifEmpty { candidates }
        }
        for (candidate in ordered) {
            if (out.size >= limit) break
            if (taken.any { QueueBuilder.isSameRecording(it, candidate) }) continue
            val artists = QueueBuilder.artistSet(candidate.artist)
            val key = artists.minOrNull()
            if (key != null) {
                val cap = if (artists.any { it in seedArtists }) QueueBuilder.SEED_ARTIST_LIMIT else QueueBuilder.PER_ARTIST_LIMIT
                val played = perArtist[key] ?: 0
                if (played >= cap) continue
                perArtist[key] = played + 1
            }
            taken += candidate
            out += candidate
        }
        return out
    }
}
