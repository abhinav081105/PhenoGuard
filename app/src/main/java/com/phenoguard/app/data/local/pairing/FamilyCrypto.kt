package com.phenoguard.app.data.local.pairing

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptography used by the pairing handshake.
 *
 * The family channel (Firebase) is only a transport; the trust anchor stays
 * out-of-band, so pairing happens in person and a third party who merely learns
 * a family id cannot join. It uses the same idea as the numeric comparison used
 * by Bluetooth:
 *
 *  1. The parent device mints a random 40-bit pairing code (8 base32 chars).
 *  2. The parent reads it out; the child types it in.
 *  3. Both sides derive the same 128-bit family key with HMAC-SHA256.
 *  4. The child device displays a 4-character verifier derived from that key.
 *     The parent types it back, proving both devices hold the same code —
 *     so a mistyped or wrong code is caught instead of silently "pairing".
 *
 * The raw code is never stored: only the derived family key is persisted.
 */
object FamilyCrypto {

    /** Crockford base32 — no I, L, O or U, so codes are hard to mistype. */
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val CODE_LENGTH = 8
    private const val KEY_BYTES = 16

    private val random = SecureRandom()

    /** Human-friendly pairing code such as `K7QM-3XPD`. */
    fun newPairingCode(): String {
        val sb = StringBuilder(CODE_LENGTH)
        repeat(CODE_LENGTH) { sb.append(ALPHABET[random.nextInt(ALPHABET.length)]) }
        val raw = sb.toString()
        return raw.substring(0, 4) + "-" + raw.substring(4)
    }

    /** Trims anything a keyboard might add and uppercases the code. */
    fun normalizeCode(input: String): String =
        input.uppercase().filter { it in ALPHABET }

    fun isPlausibleCode(input: String): Boolean = normalizeCode(input).length == CODE_LENGTH

    /** 128-bit family key derived from the pairing code. */
    fun familyKeyForCode(code: String): String {
        val normalized = normalizeCode(code)
        val derived = hmac(
            key = normalized.toByteArray(Charsets.UTF_8),
            message = "PhenoGuard/family-key/v1".toByteArray(Charsets.UTF_8)
        )
        return Base64.encodeToString(derived.copyOf(KEY_BYTES), Base64.NO_WRAP or Base64.URL_SAFE)
    }

    /** 4-character check value the parent reads off the child's screen. */
    fun verifierFor(familyKey: String): String {
        val mac = hmac(
            key = familyKey.toByteArray(Charsets.UTF_8),
            message = "PhenoGuard/confirm/v1".toByteArray(Charsets.UTF_8)
        )
        val sb = StringBuilder(4)
        for (i in 0 until 4) {
            sb.append(ALPHABET[(mac[i].toInt() and 0xFF) % ALPHABET.length])
        }
        return sb.toString()
    }

    fun verifierMatches(familyKey: String, typed: String): Boolean {
        val expected = verifierFor(familyKey)
        val given = typed.uppercase().filter { it in ALPHABET }
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            given.toByteArray(Charsets.UTF_8)
        )
    }

    fun hmac(key: ByteArray, message: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(message)
    }
}
