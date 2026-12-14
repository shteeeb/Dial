package com.music.bitchord.connect

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectTrustTest {

    private class MemoryStore : ConnectStore {
        var json: String? = null
        override fun read() = json
        override fun write(json: String) { this.json = json }
    }

    private fun key() = Base64.getEncoder().encodeToString(SoftwareConnectKey.generate().publicKey)
    private val idA = "aaaaaaaa-1111-2222-3333-444444444444"
    private val idB = "bbbbbbbb-1111-2222-3333-444444444444"

    @Test fun aKeyFromASyncMakesATrustedDevice() {
        val book = ConnectTrustBook(MemoryStore())
        book.noteFromSync(idA, "Tablet", key())
        assertEquals(1, book.activeCount())
        assertNotNull(book.keyOf(idA))
        assertEquals("Tablet", book.trusted().single().name)
    }

    @Test fun aBadKeyIsIgnored() {
        val book = ConnectTrustBook(MemoryStore())
        book.noteFromSync(idA, "Tablet", "not base64!!")
        book.noteFromSync(idA, "Tablet", Base64.getEncoder().encodeToString(ByteArray(40)))
        assertEquals(0, book.entries.value.size)
    }

    @Test fun aChangedKeyKeepsTheOldKeyAndRemovesTrust() {
        val book = ConnectTrustBook(MemoryStore())
        val first = key()
        book.noteFromSync(idA, "Tablet", first)
        book.noteFromSync(idA, "Tablet", key())
        val entry = book.entry(idA)!!
        assertTrue(entry.keyChanged)
        assertEquals(first, entry.key)
        assertEquals(0, book.activeCount())
        assertNull(book.keyOf(idA))
    }

    @Test fun trustAgainAcceptsTheNewKey() {
        val book = ConnectTrustBook(MemoryStore())
        book.noteFromSync(idA, "Tablet", key())
        val second = key()
        book.noteFromSync(idA, "Tablet", second)
        book.trustAgain(idA)
        assertEquals(1, book.activeCount())
        assertEquals(second, book.entry(idA)!!.key)
        assertFalse(book.entry(idA)!!.keyChanged)
    }

    @Test fun theSwitchTurnsADeviceOff() {
        val book = ConnectTrustBook(MemoryStore())
        book.noteFromSync(idA, "Tablet", key())
        book.noteFromSync(idB, "Phone", key())
        assertEquals(2, book.activeCount())
        book.setAllowed(idB, false)
        assertEquals(1, book.activeCount())
        assertNull(book.keyOf(idB))
        assertEquals(2, book.entries.value.size)
    }

    @Test fun theListSurvivesARestart() {
        val store = MemoryStore()
        ConnectTrustBook(store).noteFromSync(idA, "Tablet", key())
        assertEquals(1, ConnectTrustBook(store).activeCount())
    }

    @Test fun shortIdFindsTheDevice() {
        val book = ConnectTrustBook(MemoryStore())
        book.noteFromSync(idA, "Tablet", key())
        assertEquals(idA, book.byShortId("aaaaaaaa")!!.id)
        assertNull(book.byShortId("bbbbbbbb"))
    }

    @Test fun anAddressIsRemembered() {
        val book = ConnectTrustBook(MemoryStore())
        book.noteFromSync(idA, "Tablet", key())
        book.rememberAddress(idA, "192.168.1.5", 4000)
        assertEquals(4000, book.entry(idA)!!.lastPort)
    }
}
