package com.music.bitchord.connect

import com.music.bitchord.data.sync.DeviceIdentity
import com.music.bitchord.data.sync.TransferLink
import kotlinx.serialization.Serializable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Socket
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The other side is not a trusted device, or failed to prove who it is. Closed without a word. */
class ConnectRefused(message: String) : IOException(message)

/**
 * A private, mutually authenticated link between two Dial devices.
 *
 * 1. Each side sends a plain hello (protocol, device id, fresh ephemeral
 *    P-256 key) and reads the other's. No name, no song data.
 * 2. Both derive two AES-256-GCM keys with ECDH and HKDF-SHA256 (label
 *    `dial connect v1`), one for each direction.
 * 3. A side that does not know the other id as a trusted device closes the
 *    socket at this point. Else each side sends one sealed `auth` frame: an
 *    ECDSA signature, made with its long-term key, over both ephemeral keys,
 *    both ids and its role. The signature is checked against the key that
 *    Cloud Sync showed for that id.
 * 4. From then on every frame is sealed: type and JSON body, a counter as the
 *    nonce, the type in the authenticated data.
 *
 * A device on the same network without a trusted key gets nothing. A device in
 * the middle cannot read or change frames (the signature covers both ephemeral
 * keys). A recording of an old link is of no use (fresh keys every time).
 *
 * No Android classes here, so the loopback tests can run it. It never logs keys,
 * signatures or bodies.
 */
class ConnectLink private constructor(
    private val input: DataInputStream,
    private val output: DataOutputStream,
    private val sendKey: ByteArray,
    private val receiveKey: ByteArray,
    /** The other device's id. */
    val peerId: String,
) {
    private var sent = 0L
    private var received = 0L

    @Serializable
    private data class Hello(val protocol: Int = PROTOCOL, val id: String, val key: String)

    @Synchronized
    fun send(type: String, body: ByteArray = ByteArray(0)) {
        val typeBytes = type.encodeToByteArray()
        val nonce = nonce(sent++)
        val cipher = Cipher.getInstance(AES)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(sendKey, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(typeBytes)
        val sealed = cipher.doFinal(body)
        val frame = ByteBuffer.allocate(1 + typeBytes.size + sealed.size).put(typeBytes.size.toByte()).put(typeBytes).put(sealed).array()
        TransferLink.writeFrame(output, frame, MAX_FRAME)
    }

    /** The next sealed message. Throws when a frame does not open: the link must then be closed. */
    fun receive(): Pair<String, ByteArray> {
        val frame = TransferLink.readFrame(input, MAX_FRAME)
        if (frame.isEmpty()) throw ConnectRefused("Empty frame")
        val typeLength = frame[0].toInt() and 0xff
        if (typeLength == 0 || 1 + typeLength > frame.size) throw ConnectRefused("Bad frame")
        val typeBytes = frame.copyOfRange(1, 1 + typeLength)
        val sealed = frame.copyOfRange(1 + typeLength, frame.size)
        val cipher = Cipher.getInstance(AES)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(receiveKey, "AES"), GCMParameterSpec(128, nonce(received++)))
        cipher.updateAAD(typeBytes)
        val body = try {
            cipher.doFinal(sealed)
        } catch (e: Exception) {
            throw ConnectRefused("A frame did not open")
        }
        return typeBytes.decodeToString() to body
    }

    companion object {
        const val PROTOCOL = 1
        const val MAX_HELLO = 4 * 1024
        const val MAX_FRAME = 1024 * 1024
        const val HANDSHAKE_MS = 5_000L
        private const val AES = "AES/GCM/NoPadding"
        private val INFO = "dial connect v1".encodeToByteArray()
        private val AUTH_LABEL = "dial connect auth v1".encodeToByteArray()

        /**
         * Runs the handshake on [socket]. [initiator] is the side that connected.
         * [keyOf] gives the public key of a trusted device by id, or null for an
         * id that is not trusted. Throws [ConnectRefused] (or an IO error) when
         * the other side is not trusted, is wrong, or is too slow; the caller closes the socket.
         */
        fun open(
            socket: Socket,
            initiator: Boolean,
            myId: String,
            myKey: ConnectKey,
            keyOf: (String) -> ByteArray?,
            timeoutMs: Long = HANDSHAKE_MS,
        ): ConnectLink {
            val deadline = System.nanoTime() + timeoutMs * 1_000_000L
            fun arm() {
                val left = (deadline - System.nanoTime()) / 1_000_000L
                if (left <= 0) throw ConnectRefused("Handshake too slow")
                socket.soTimeout = left.toInt().coerceAtLeast(1)
            }
            val input = DataInputStream(socket.getInputStream().buffered())
            val output = DataOutputStream(socket.getOutputStream().buffered())
            val json = ConnectMessages.json

            val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(CURVE)) }.generateKeyPair()
            val mine = pair.public.encoded
            arm()
            TransferLink.writeFrame(
                output,
                json.encodeToString(Hello.serializer(), Hello(id = myId, key = base64(mine))).encodeToByteArray(),
                MAX_HELLO,
            )
            arm()
            val theirs = try {
                json.decodeFromString(Hello.serializer(), TransferLink.readFrame(input, MAX_HELLO).decodeToString())
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                throw ConnectRefused("Bad hello")
            }
            if (theirs.protocol != PROTOCOL || !DeviceIdentity.isValidId(theirs.id) || theirs.id == myId) {
                throw ConnectRefused("Bad hello")
            }
            // An id that is not a trusted device gets nothing more.
            val theirIdentityKey = keyOf(theirs.id) ?: throw ConnectRefused("Unknown device")
            val theirKey = runCatching { unbase64(theirs.key) }.getOrElse { throw ConnectRefused("Bad hello") }
            val theirPublic = runCatching {
                KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(theirKey))
            }.getOrElse { throw ConnectRefused("Bad key") }
            val secret = KeyAgreement.getInstance("ECDH").run {
                init(pair.private)
                doPhase(theirPublic, true)
                generateSecret()
            }
            val (initKey, respKey) = if (initiator) mine to theirKey else theirKey to mine
            val (initId, respId) = if (initiator) myId to theirs.id else theirs.id to myId
            val salt = MessageDigest.getInstance("SHA-256").digest(initKey + respKey)
            val okm = TransferLink.hkdf(secret, salt, INFO, 64)
            val toResponder = okm.copyOfRange(0, 32)
            val toInitiator = okm.copyOfRange(32, 64)
            val link = ConnectLink(
                input = input,
                output = output,
                sendKey = if (initiator) toResponder else toInitiator,
                receiveKey = if (initiator) toInitiator else toResponder,
                peerId = theirs.id,
            )

            val myRole: Byte = if (initiator) 0 else 1
            val theirRole: Byte = if (initiator) 1 else 0
            link.send(ConnectMessages.AUTH, myKey.sign(authData(initKey, respKey, initId, respId, myRole)))
            arm()
            val (type, signature) = link.receive()
            if (type != ConnectMessages.AUTH ||
                !ConnectSignatures.verify(theirIdentityKey, authData(initKey, respKey, initId, respId, theirRole), signature)
            ) {
                throw ConnectRefused("Not proven")
            }
            socket.soTimeout = 0
            return link
        }

        private fun authData(initKey: ByteArray, respKey: ByteArray, initId: String, respId: String, role: Byte): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(
                AUTH_LABEL + initKey + respKey + initId.encodeToByteArray() + respId.encodeToByteArray() + byteArrayOf(role),
            )

        private fun nonce(counter: Long): ByteArray = ByteBuffer.allocate(12).putInt(0).putLong(counter).array()
        private fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
        private fun unbase64(text: String): ByteArray = Base64.getDecoder().decode(text)
    }
}
