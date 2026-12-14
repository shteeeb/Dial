package com.music.bitchord

import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.data.sources.SourceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A saved source list can name a kind that this build no longer has. */
class RetiredSourceTest {

    /** As a build with the Monochrome source saved it, with Monochrome switched on. */
    private val saved = """
        [
          {"id":"a","kind":"ADDON","label":"First","baseUrl":"https://one.example.com","enabled":true},
          {"id":"m","kind":"MONOCHROME","label":"","baseUrl":"","enabled":true},
          {"id":"b","kind":"ADDON","label":"Second","baseUrl":"https://two.example.com","enabled":false},
          {"id":"j","kind":"JIOSAAVN","enabled":true},
          {"id":"y","kind":"YOUTUBE","enabled":true}
        ]
    """.trimIndent()

    @Test
    fun `a saved Monochrome entry is dropped and the other sources stay as they were`() {
        val loaded = SourceRegistry.sourcesForInit(
            SourceRegistry.decodeStored(saved),
            forceJioSaavnOff = false,
        )

        assertEquals(listOf("a", "b", "j", "y"), loaded.map { it.id })
        assertEquals(listOf(true, false, true, true), loaded.map { it.enabled })
        assertEquals(listOf("First", "Second", "", ""), loaded.map { it.label })
    }

    @Test
    fun `a saved list with only retired kinds gets the built-in sources again`() {
        val loaded = SourceRegistry.sourcesForInit(
            SourceRegistry.decodeStored("""[{"id":"m","kind":"MONOCHROME","enabled":true}]"""),
            forceJioSaavnOff = false,
        )

        assertEquals(listOf(SourceKind.JIOSAAVN, SourceKind.YOUTUBE), loaded.map { it.kind })
        assertTrue(loaded.single { it.kind == SourceKind.YOUTUBE }.enabled)
    }
}
