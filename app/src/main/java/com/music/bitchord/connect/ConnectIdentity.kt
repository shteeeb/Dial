package com.music.bitchord.connect

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.music.bitchord.auth.EncryptedPrefs
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * The long-term signing key of this install, used by Dial Connect to prove
 * which device it is. A new id (cleared data, a restored or cloned install)
 * always has a new key, because the key is not in any backup.
 */
interface ConnectKey {
    /** X.509 encoding of the public key. */
    val publicKey: ByteArray

    /** An ECDSA signature (SHA-256) over [data]. */
    fun sign(data: ByteArray): ByteArray
}

/** A key held in memory, for the tests and for the fallback when the Keystore cannot be used. */
class SoftwareConnectKey(private val pair: KeyPair) : ConnectKey {
    override val publicKey: ByteArray get() = pair.public.encoded

    override fun sign(data: ByteArray): ByteArray = ConnectSignatures.sign(pair.private, data)

    /** PKCS#8 encoding of the private key, for the encrypted fallback store. */
    fun privateEncoded(): ByteArray = pair.private.encoded

    companion object {
        fun generate(): SoftwareConnectKey = SoftwareConnectKey(
            KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(CURVE)) }.generateKeyPair(),
        )

        fun fromEncoded(publicKey: ByteArray, privateKey: ByteArray): SoftwareConnectKey {
            val factory = KeyFactory.getInstance("EC")
            return SoftwareConnectKey(
                KeyPair(
                    factory.generatePublic(X509EncodedKeySpec(publicKey)),
                    factory.generatePrivate(PKCS8EncodedKeySpec(privateKey)),
                ),
            )
        }
    }
}

/** Signatures and public keys, as Dial Connect uses them. */
object ConnectSignatures {
    fun sign(key: PrivateKey, data: ByteArray): ByteArray =
        Signature.getInstance(ALGORITHM).run {
            initSign(key)
            update(data)
            sign()
        }

    /** Whether [signature] over [data] was made by the private half of [publicKey]. False on any error. */
    fun verify(publicKey: ByteArray, data: ByteArray, signature: ByteArray): Boolean = runCatching {
        Signature.getInstance(ALGORITHM).run {
            initVerify(decode(publicKey))
            update(data)
            verify(signature)
        }
    }.getOrDefault(false)

    /** Whether [bytes] are an X.509 P-256 public key. */
    fun isValidPublicKey(bytes: ByteArray): Boolean = runCatching {
        val key = decode(bytes)
        key.algorithm == "EC" && key.encoded.size in 60..120
    }.getOrDefault(false)

    private fun decode(bytes: ByteArray): PublicKey =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))

    private const val ALGORITHM = "SHA256withECDSA"
}

/** The Android Keystore key: the private half never leaves the device. */
private class KeystoreConnectKey(private val privateKey: PrivateKey, override val publicKey: ByteArray) : ConnectKey {
    override fun sign(data: ByteArray): ByteArray = ConnectSignatures.sign(privateKey, data)
}

const val CURVE = "secp256r1"

/**
 * This install's [ConnectKey]. The Keystore holds it where it can; a device
 * whose Keystore fails keeps a software key in the encrypted preferences. If
 * both fail, Dial Connect is not available on this device.
 */
object ConnectIdentity {

    @Volatile
    private var cached: ConnectKey? = null

    @Volatile
    private var failed = false

    /** The key, made on first use. Not on the main thread when a new key has to be made. */
    @Synchronized
    fun get(context: Context): ConnectKey? {
        cached?.let { return it }
        if (failed) return null
        val made = fromKeystore() ?: fromEncryptedPrefs(context.applicationContext)
        if (made == null) failed = true
        cached = made
        return made
    }

    /** The public key as base64, or null when no key is available. */
    fun publicKeyBase64(context: Context): String? =
        get(context)?.let { Base64.getEncoder().encodeToString(it.publicKey) }

    private fun fromKeystore(): ConnectKey? = runCatching {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(ALIAS)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
                initialize(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(ECGenParameterSpec(CURVE))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .build(),
                )
                generateKeyPair()
            }
        }
        val private = store.getKey(ALIAS, null) as PrivateKey
        val public = store.getCertificate(ALIAS).publicKey.encoded
        KeystoreConnectKey(private, public).also { probe(it) }
    }.getOrNull()

    private fun fromEncryptedPrefs(context: Context): ConnectKey? = runCatching {
        val prefs = EncryptedPrefs.open(context, KEY_PREFS, KEY_PLAIN_PREFS)
        val pub = prefs.getString(KEY_PUBLIC, null)
        val priv = prefs.getString(KEY_PRIVATE, null)
        if (pub != null && priv != null) {
            runCatching {
                SoftwareConnectKey.fromEncoded(Base64.getDecoder().decode(pub), Base64.getDecoder().decode(priv))
            }.getOrNull()?.let { return@runCatching it }
        }
        val fresh = SoftwareConnectKey.generate()
        prefs.edit()
            .putString(KEY_PUBLIC, Base64.getEncoder().encodeToString(fresh.publicKey))
            .putString(KEY_PRIVATE, Base64.getEncoder().encodeToString(fresh.privateEncoded()))
            .commit()
        fresh
    }.getOrNull()

    /** A key that cannot sign is no key: some Keystores make one and then fail on use. */
    private fun probe(key: ConnectKey) {
        val data = "probe".encodeToByteArray()
        check(ConnectSignatures.verify(key.publicKey, data, key.sign(data)))
    }

    private const val ALIAS = "dial_connect_identity"
    const val KEY_PREFS = "dial_connect_key"
    const val KEY_PLAIN_PREFS = "dial_connect_key_plain"
    private const val KEY_PUBLIC = "public"
    private const val KEY_PRIVATE = "private"
}
