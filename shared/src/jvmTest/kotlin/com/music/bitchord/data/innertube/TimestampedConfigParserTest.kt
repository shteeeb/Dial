package com.music.bitchord.data.innertube

import com.metrolist.innertubex.extraction.PlayerConfig
import com.metrolist.innertubex.extraction.YtConfigParser
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TimestampedConfigParserTest {

    private val player = "/s/player/6a2b8527/player_ias.vflset/en_US/base.js"
    private val asked = mutableListOf<String>()
    private val kept = object : InnerTubeXResolver.ConfigStore {
        val values = mutableMapOf<String, Any>()
        override fun getString(key: String) = values[key] as String?
        override fun getLong(key: String) = values[key] as Long?
        override fun putString(key: String, value: String) { values[key] = value }
        override fun putLong(key: String, value: Long) { values[key] = value }
    }

    private fun parser(timestamp: Int?, playerUrl: String = player, script: () -> String?) =
        TimestampedConfigParser(
            delegate = object : YtConfigParser {
                override suspend fun fetchConfig(videoId: String, useLoginCookies: Boolean) =
                    PlayerConfig(playerUrl, timestamp, null, null, null)
            },
            fetchScript = { url -> asked += url; script() },
            store = { kept },
        )

    @Test
    fun aTimestampTheLibraryFoundIsKept() = runBlocking {
        val config = parser(20001) { "signatureTimestamp:20002" }.fetchConfig("id", false)

        assertEquals(20001, config.signatureTimestamp)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun aMissingOneIsReadFromThePlayerScriptOnce() = runBlocking {
        val parser = parser(null) { """var a={costs:11111,signatureTimestamp:20434};""" }

        assertEquals(20434, parser.fetchConfig("one", false).signatureTimestamp)
        assertEquals(20434, parser.fetchConfig("two", false).signatureTimestamp)
        assertEquals(listOf("https://www.youtube.com$player"), asked)
    }

    @Test
    fun theOtherScriptOfOnePlayerIsNotFetched() = runBlocking {
        parser(null) { "sts:20434" }.fetchConfig("id", false)
        val embed = "https://www.youtube.com/s/player/6a2b8527/player_embed.vflset/en_US/base.js"
        val config = parser(null, playerUrl = embed) { error("no second fetch") }.fetchConfig("id", false)

        assertEquals(20434, config.signatureTimestamp)
        assertEquals(1, asked.size)
    }

    @Test
    fun theNextRunUsesTheKeptNumber() = runBlocking {
        parser(null) { "sts:20434" }.fetchConfig("id", false)
        val config = parser(null) { error("no second fetch") }.fetchConfig("id", false)

        assertEquals(20434, config.signatureTimestamp)
        assertEquals(1, asked.size)
    }

    @Test
    fun aFailedFetchIsTriedAgain() = runBlocking {
        var fail = true
        val parser = parser(null) { if (fail) error("offline") else "sts:20434" }

        assertNull(parser.fetchConfig("id", false).signatureTimestamp)
        fail = false
        assertEquals(20434, parser.fetchConfig("id", false).signatureTimestamp)
    }

    @Test
    fun aUrlThatIsNotAPlayerIsNotFetched() = runBlocking {
        val config = parser(null, playerUrl = "https://example.com/base.js") { "sts:20434" }.fetchConfig("id", false)

        assertNull(config.signatureTimestamp)
        assertEquals(emptyList<String>(), asked)
    }
}
