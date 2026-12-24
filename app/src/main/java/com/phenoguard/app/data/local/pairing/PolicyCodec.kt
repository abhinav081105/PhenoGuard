package com.phenoguard.app.data.local.pairing

import android.util.Base64
import org.json.JSONObject

/**
 * A household policy the parent can send to the child device without a server.
 *
 * The parent generates a short signed token (the "policy code"); the child
 * pastes it once on their device. The HMAC is keyed with the family key that
 * both devices derived during pairing, so a tampered token is rejected and a
 * token from a different family cannot be replayed.
 */
data class FamilyPolicy(
    val dailyLimitMinutes: Int,
    val bedtimeEnabled: Boolean,
    val bedtimeStartMinutes: Int,
    val bedtimeEndMinutes: Int,
    val restrictedPackages: Set<String> = emptySet(),
    val issuedAt: Long = System.currentTimeMillis()
)

object PolicyCodec {

    private const val PREFIX = "PG1"
    private const val MAC_BYTES = 10

    /** Produces a token like `PG1.eyJ2Ijox... .9f3a...`. */
    fun encode(policy: FamilyPolicy, familyKey: String): String {
        val payload = JSONObject()
            .put("v", 1)
            .put("limit", policy.dailyLimitMinutes)
            .put("bed", policy.bedtimeEnabled)
            .put("bedStart", policy.bedtimeStartMinutes)
            .put("bedEnd", policy.bedtimeEndMinutes)
            .put("restricted", org.json.JSONArray(policy.restrictedPackages))
            .put("issued", policy.issuedAt)
            .toString()

        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        val mac = FamilyCrypto.hmac(familyKey.toByteArray(Charsets.UTF_8), payloadBytes)
        val encodedPayload = Base64.encodeToString(payloadBytes, Base64.NO_WRAP or Base64.URL_SAFE)
        val encodedMac = Base64.encodeToString(
            mac.copyOf(MAC_BYTES),
            Base64.NO_WRAP or Base64.URL_SAFE
        )
        return "$PREFIX.$encodedPayload.$encodedMac"
    }

    /**
     * Verifies and parses a token. Returns null when the signature does not
     * match — a rejected token must never be partially applied.
     */
    fun decode(token: String, familyKey: String): FamilyPolicy? {
        val parts = token.trim().split(".")
        if (parts.size != 3) return null
        if (!parts[0].equals(PREFIX, ignoreCase = true)) return null

        val payloadBytes = runCatching {
            Base64.decode(parts[1], Base64.NO_WRAP or Base64.URL_SAFE)
        }.getOrNull() ?: return null
        val givenMac = runCatching {
            Base64.decode(parts[2], Base64.NO_WRAP or Base64.URL_SAFE)
        }.getOrNull() ?: return null

        val expected = FamilyCrypto.hmac(familyKey.toByteArray(Charsets.UTF_8), payloadBytes)
            .copyOf(MAC_BYTES)
        if (!java.security.MessageDigest.isEqual(expected, givenMac)) return null

        return runCatching {
            val json = JSONObject(String(payloadBytes, Charsets.UTF_8))
            FamilyPolicy(
                dailyLimitMinutes = json.optInt("limit", 120).coerceIn(15, 600),
                bedtimeEnabled = json.optBoolean("bed", false),
                bedtimeStartMinutes = json.optInt("bedStart", 21 * 60).coerceIn(0, 1439),
                bedtimeEndMinutes = json.optInt("bedEnd", 7 * 60).coerceIn(0, 1439),
                restrictedPackages = buildSet {
                    val arr = json.optJSONArray("restricted") ?: org.json.JSONArray()
                    for (i in 0 until arr.length()) {
                        arr.optString(i, "").takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                },
                issuedAt = json.optLong("issued", 0L)
            )
        }.getOrNull()
    }

    /** Compact display form: first and last part only. */
    fun abbreviate(token: String, keep: Int = 28): String =
        if (token.length <= keep) token else token.take(keep) + "…"
}
