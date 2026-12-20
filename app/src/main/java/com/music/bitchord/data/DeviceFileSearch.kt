package com.music.bitchord.data

import com.music.bitchord.data.model.Song
import java.text.Normalizer

/**
 * The search of the listener's own music folder, for the file that is a song
 * from another service: by the words of its title, artist and album.
 * Pure, so the order of the answers can be tested.
 */
object DeviceFileSearch {
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
    private val MARKS = Regex("\\p{M}+")

    /** [text] in lower case, without accents, as a list of words. */
    internal fun words(text: String): List<String> =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(MARKS, "")
            .split(NON_WORD)
            .filter { it.isNotEmpty() }

    /**
     * The files of [files] that [query] describes, best first. A file is an
     * answer when at least half of the words asked for are in its title,
     * artist or album: the words of a Spotify title and artist are not the
     * file's tags word for word. A file with the whole title ranks first.
     */
    fun search(files: List<Song>, query: String, limit: Int = 60): List<Song> {
        val asked = words(query).distinct()
        if (asked.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<Int, Song>>()
        for (file in files) {
            val title = words(file.title)
            val haystack = (title + words(file.artist) + words(file.albumName.orEmpty())).toHashSet()
            val found = asked.count { word -> haystack.any { it == word || (word.length >= 3 && it.startsWith(word)) } }
            if (found == 0 || found * 2 < asked.size) continue
            val wholeTitle = title.isNotEmpty() && title.all { it in asked }
            scored += (found * 2 + if (wholeTitle) 3 else 0) to file
        }
        return scored
            .sortedWith(compareByDescending<Pair<Int, Song>> { it.first }.thenBy { it.second.title.lowercase() })
            .map { it.second }
            .distinctBy { it.localUri ?: it.videoId }
            .take(limit)
    }
}

/**
 * The files of the music folder set in Settings (all the music of the device
 * where none is set), read once for a run of searches and then searched by
 * [DeviceFileSearch.search]. One for each sheet that offers the search.
 */
class DeviceFileIndex(private val context: android.content.Context) {
    private var files: List<Song>? = null

    suspend fun search(query: String): Result<List<Song>> = runCatching {
        val all = files ?: LocalMediaRepository.getLocalMusic(context).also { files = it }
        DeviceFileSearch.search(all, query)
    }
}
