package com.music.bitchord.data.spotify

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The rows of a playlist as Spotify's web player query sends them, each in a
 * file under resources/spotify. The shapes follow real answers that other
 * projects have written down; the names in them are made up.
 */
class SpotifyRowShapesTest {
    private fun row(name: String): SpotifyTrack {
        val text = javaClass.getResource("/spotify/$name.json")!!.readText()
        return parseTrackPage(Json.parseToJsonElement(text).jsonObject).first.single()
    }

    @Test
    fun aPlaylistTrackHasItsRuntime() {
        val track = row("playlist-track")
        assertEquals("Catalogue Song", track.title)
        assertEquals("Catalogue Artist", track.artist)
        assertEquals("Catalogue Album", track.album)
        assertEquals(215484, track.durationMs)
        assertEquals(false, track.isLocalFile)
    }
}
