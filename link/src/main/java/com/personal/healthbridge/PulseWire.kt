package com.personal.healthbridge

import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal data class Pulse(val ms: Long, val bpm: Int) {
    init { require(ms > 0 && bpm in 1..300) }
}

// Only over an authenticated, encrypted RFCOMM socket to a system-bonded peer.
// Pairing is explicit on both screens. A fresh challenge in each direction
// prevents replay, including a stale acknowledgment after a failed write.
internal object PulseWire {
    val service: UUID = UUID.fromString("6cc0ad64-8531-48b1-bf52-090a3c36487d")
    const val LIMIT = 600
    const val WEEK = 7L * 86_400_000
    private const val PAIR = 0x484c5001
    private const val SEND = 0x484c5301
    private val random = SecureRandom()
    fun secret() = ByteArray(32).also(random::nextBytes)
    fun code(key: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(key)
        .take(3).joinToString("") { "%02X".format(it) }

    private fun proof(key: ByteArray, role: Int, vararg parts: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            update(role.toByte())
            parts.forEach { update(it) }
            doFinal()
        }

    private fun DataInputStream.token() = ByteArray(32).also { readFully(it) }
    private fun DataInputStream.checkToken(expected: ByteArray) {
        if (!MessageDigest.isEqual(token(), expected)) throw IOException("Authentication failed")
    }

    fun request(input: DataInputStream, out: DataOutputStream, key: ByteArray) {
        out.writeInt(PAIR)
        out.write(key)
        out.flush()
        input.checkToken(proof(key, 0))
    }

    fun send(input: DataInputStream, out: DataOutputStream, key: ByteArray, batch: List<Pulse>) {
        require(batch.size in 1..LIMIT)
        val nonce = secret()
        out.writeInt(SEND)
        out.write(nonce)
        out.flush()
        val challenge = input.token()
        input.checkToken(proof(key, 1, nonce, challenge))
        val bytes = ByteArrayOutputStream().apply {
            val stream = DataOutputStream(this)
            for (p in batch) {
                stream.writeLong(p.ms)
                stream.writeInt(p.bpm)
            }
        }.toByteArray()
        val signature = proof(key, 2, nonce, challenge, bytes)
        out.writeInt(batch.size)
        out.write(bytes)
        out.write(signature)
        out.flush()
        input.checkToken(proof(key, 3, signature))
    }

    suspend fun receive(input: DataInputStream, out: DataOutputStream, key: ByteArray?,
                        pair: (ByteArray) -> Unit, save: suspend (List<Pulse>) -> Unit) {
        when (input.readInt()) {
            PAIR -> {
                require(key == null)
                val candidate = input.token()
                pair(candidate)
                out.write(proof(candidate, 0))
            }
            SEND -> {
                requireNotNull(key)
                val nonce = input.token()
                val challenge = secret()
                out.write(challenge)
                out.write(proof(key, 1, nonce, challenge))
                out.flush()
                val count = input.readInt()
                require(count in 1..LIMIT)
                val bytes = ByteArray(12 * count).also { input.readFully(it) }
                val signature = proof(key, 2, nonce, challenge, bytes)
                input.checkToken(signature)
                val stream = DataInputStream(ByteArrayInputStream(bytes))
                save(List(count) { Pulse(stream.readLong(), stream.readInt()) })
                out.write(proof(key, 3, signature))
            }
            else -> throw IOException("Unsupported protocol")
        }
        out.flush()
    }
}
