package com.music.bitchord.connect

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * One device that Cloud Sync has shown to this device, with the public key it
 * published. [allowed] is the user's switch. [keyChanged] is set when a later
 * manifest showed a different key for the same id: the old key stays, and the
 * device is not trusted until the user taps "Trust Again" ([pendingKey] is
 * the key that tap would accept).
 */
@Serializable
data class TrustedDevice(
    val id: String,
    val name: String,
    /** X.509 public key, base64. */
    val key: String,
    val firstSeen: Long,
    val allowed: Boolean = true,
    val keyChanged: Boolean = false,
    val pendingKey: String? = null,
    /** The last address and port this device was reached at, to try first. */
    val lastHost: String? = null,
    val lastPort: Int = 0,
) {
    val isTrusted: Boolean get() = allowed && !keyChanged
}

/** Where the trust list is written. [AndroidConnectStore] in the app, memory in the tests. */
interface ConnectStore {
    fun read(): String?
    fun write(json: String)
}

/**
 * The devices this device may talk to with Dial Connect.
 *
 * Only a key that came out of a Cloud Sync manifest ([noteFromSync]) makes a
 * trusted device. A key from a Transfer Setup or from an import never does,
 * because those paths do not prove that the same person owns the store.
 */
class ConnectTrustBook(
    private val store: ConnectStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(TrustedDevice.serializer())

    private val _entries = MutableStateFlow(load())

    /** Every device that published a key, switched on or off. */
    val entries: StateFlow<List<TrustedDevice>> = _entries.asStateFlow()

    private fun load(): List<TrustedDevice> =
        store.read()?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    @Synchronized
    private fun update(change: (List<TrustedDevice>) -> List<TrustedDevice>) {
        val next = change(_entries.value)
        if (next == _entries.value) return
        store.write(json.encodeToString(serializer, next))
        _entries.value = next
    }

    /**
     * A manifest from the sync store showed [keyBase64] for [id]. Unknown ids
     * are added; a known id with another key is marked [TrustedDevice.keyChanged].
     * A key that is not a P-256 public key is ignored.
     */
    fun noteFromSync(id: String, name: String, keyBase64: String) {
        val bytes = runCatching { Base64.getDecoder().decode(keyBase64) }.getOrNull() ?: return
        if (!ConnectSignatures.isValidPublicKey(bytes)) return
        update { list ->
            val known = list.firstOrNull { it.id == id }
            when {
                known == null -> list + TrustedDevice(id, name.ifBlank { id.take(8) }, keyBase64, now())
                known.key == keyBase64 -> list.map {
                    if (it.id == id && name.isNotBlank() && it.name != name) it.copy(name = name) else it
                }
                else -> list.map {
                    if (it.id == id) it.copy(keyChanged = true, pendingKey = keyBase64) else it
                }
            }
        }
    }

    fun setAllowed(id: String, allowed: Boolean) =
        update { list -> list.map { if (it.id == id) it.copy(allowed = allowed) else it } }

    /** Accepts the key a changed device now shows. */
    fun trustAgain(id: String) = update { list ->
        list.map {
            if (it.id == id && it.pendingKey != null) it.copy(key = it.pendingKey, pendingKey = null, keyChanged = false) else it
        }
    }

    fun rememberAddress(id: String, host: String, port: Int) =
        update { list -> list.map { if (it.id == id) it.copy(lastHost = host, lastPort = port) else it } }

    fun forget(id: String) = update { list -> list.filterNot { it.id == id } }

    /** The devices that may connect and be connected to now. */
    fun trusted(): List<TrustedDevice> = _entries.value.filter { it.isTrusted }

    fun entry(id: String): TrustedDevice? = _entries.value.firstOrNull { it.id == id }

    /** The public key of [id] if it is a trusted device, else null. */
    fun keyOf(id: String): ByteArray? =
        entry(id)?.takeIf { it.isTrusted }?.let { runCatching { Base64.getDecoder().decode(it.key) }.getOrNull() }

    /** The count the tap rule uses: devices that are switched on and not in doubt. */
    fun activeCount(): Int = trusted().size

    /** The trusted device whose id starts with [shortId] (8 characters, without dashes). */
    fun byShortId(shortId: String): TrustedDevice? =
        trusted().firstOrNull { it.id.replace("-", "").take(shortId.length) == shortId }
}

/** The app's trust list, in its own preference file. */
object ConnectTrust {
    @Volatile
    private var book: ConnectTrustBook? = null

    @Synchronized
    fun get(context: Context): ConnectTrustBook =
        book ?: ConnectTrustBook(AndroidConnectStore(context.applicationContext)).also { book = it }

    /** The book once [get] ran, or null before that. */
    fun peek(): ConnectTrustBook? = book
}

private class AndroidConnectStore(context: Context) : ConnectStore {
    private val prefs: SharedPreferences = context.getSharedPreferences(ConnectSettings.PREFS, Context.MODE_PRIVATE)
    override fun read(): String? = prefs.getString("trusted", null)
    override fun write(json: String) {
        prefs.edit().putString("trusted", json).apply()
    }
}
