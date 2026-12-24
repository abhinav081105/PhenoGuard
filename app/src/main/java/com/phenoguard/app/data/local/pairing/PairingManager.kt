package com.phenoguard.app.data.local.pairing

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/** Which side of the family this device is on. */
enum class PairingRole { NONE, PARENT, CHILD }

/**
 * Everything the UI needs to render the pairing flow, in one immutable value.
 */
data class PairingSnapshot(
    val role: PairingRole = PairingRole.NONE,
    val familyKey: String? = null,
    /** Parent: the code currently shown to the child. */
    val hostCode: String? = null,
    val hostExpiresAt: Long = 0L,
    /** Child: the code the parent dictated to this device. */
    val joinCode: String? = null,
    /** Child: the 4-character check value the parent must confirm. */
    val joinVerifier: String? = null,
    val peerLabel: String? = null,
    val pairedAt: Long = 0L
) {
    val paired: Boolean get() = familyKey != null

    fun hostingLive(now: Long = System.currentTimeMillis()): Boolean =
        hostCode != null && hostExpiresAt > now

    fun joiningLive(now: Long = System.currentTimeMillis()): Boolean =
        joinVerifier != null
}

/**
 * Offline, two-way pairing state machine.
 *
 * Parent:  startHosting() → shows code → (child joins) → confirmVerifier()
 * Child:   joinWithCode(code) → shows verifier → completeJoining()
 *
 * Both devices end up holding the same derived family key, which is what
 * policy codes and the tamper watch use for authentication.
 */
class PairingManager private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private var listeners = mutableListOf<(PairingSnapshot) -> Unit>()

    fun observe(listener: (PairingSnapshot) -> Unit) {
        listeners.add(listener)
        listener(snapshot())
    }

    fun removeObserver(listener: (PairingSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    fun snapshot(): PairingSnapshot = PairingSnapshot(
        role = runCatching { PairingRole.valueOf(prefs.getString(KEY_ROLE, "NONE") ?: "NONE") }
            .getOrDefault(PairingRole.NONE),
        familyKey = prefs.getString(KEY_FAMILY_KEY, null),
        hostCode = prefs.getString(KEY_HOST_CODE, null),
        hostExpiresAt = prefs.getLong(KEY_HOST_EXPIRES, 0L),
        joinCode = prefs.getString(KEY_JOIN_CODE, null),
        joinVerifier = prefs.getString(KEY_JOIN_VERIFIER, null),
        peerLabel = prefs.getString(KEY_PEER, null),
        pairedAt = prefs.getLong(KEY_PAIRED_AT, 0L)
    )

    private fun publish() {
        val snap = snapshot()
        listeners.toList().forEach { it(snap) }
    }

    // ── Parent side ─────────────────────────────────────────────────────────

    /** Mints and stores a fresh pairing code, valid for ten minutes. */
    fun startHosting(): String {
        val code = FamilyCrypto.newPairingCode()
        prefs.edit()
            .putString(KEY_HOST_CODE, code)
            .putLong(KEY_HOST_EXPIRES, System.currentTimeMillis() + CODE_TTL_MS)
            .apply()
        publish()
        return code
    }

    fun cancelHosting() {
        prefs.edit().remove(KEY_HOST_CODE).remove(KEY_HOST_EXPIRES).apply()
        publish()
    }

    /**
     * Parent types the 4-character verifier shown on the child device.
     * Only a matching verifier completes the pairing.
     */
    fun confirmVerifier(typed: String): Boolean {
        val code = prefs.getString(KEY_HOST_CODE, null) ?: return false
        if (!snapshot().hostingLive()) return false
        val key = FamilyCrypto.familyKeyForCode(code)
        if (!FamilyCrypto.verifierMatches(key, typed)) return false

        prefs.edit()
            .putString(KEY_ROLE, PairingRole.PARENT.name)
            .putString(KEY_FAMILY_KEY, key)
            .putString(KEY_PEER, "Child device")
            .putLong(KEY_PAIRED_AT, System.currentTimeMillis())
            .remove(KEY_HOST_CODE)
            .remove(KEY_HOST_EXPIRES)
            .apply()
        publish()
        return true
    }

    // ── Child side ──────────────────────────────────────────────────────────

    /**
     * Child device joins with the code the parent read out. Returns the
     * verifier to display, or null when the code is malformed.
     */
    fun joinWithCode(input: String): String? {
        if (!FamilyCrypto.isPlausibleCode(input)) return null
        val key = FamilyCrypto.familyKeyForCode(input)
        val verifier = FamilyCrypto.verifierFor(key)
        prefs.edit()
            .putString(KEY_JOIN_CODE, FamilyCrypto.normalizeCode(input))
            .putString(KEY_JOIN_VERIFIER, verifier)
            .apply()
        publish()
        return verifier
    }

    /** Child confirms the parent validated the verifier. */
    fun completeJoining(): Boolean {
        val code = prefs.getString(KEY_JOIN_CODE, null) ?: return false
        val key = FamilyCrypto.familyKeyForCode(code)
        prefs.edit()
            .putString(KEY_ROLE, PairingRole.CHILD.name)
            .putString(KEY_FAMILY_KEY, key)
            .putString(KEY_PEER, "Parent device")
            .putLong(KEY_PAIRED_AT, System.currentTimeMillis())
            .remove(KEY_JOIN_CODE)
            .remove(KEY_JOIN_VERIFIER)
            .apply()
        publish()
        return true
    }

    fun cancelJoining() {
        prefs.edit().remove(KEY_JOIN_CODE).remove(KEY_JOIN_VERIFIER).apply()
        publish()
    }

    // ── Shared ──────────────────────────────────────────────────────────────

    fun unpair() {
        prefs.edit().clear().apply()
        publish()
    }

    companion object {
        private const val PREFS = "phenoguard_pairing"
        private const val KEY_ROLE = "role"
        private const val KEY_FAMILY_KEY = "family_key"
        private const val KEY_HOST_CODE = "host_code"
        private const val KEY_HOST_EXPIRES = "host_expires"
        private const val KEY_JOIN_CODE = "join_code"
        private const val KEY_JOIN_VERIFIER = "join_verifier"
        private const val KEY_PEER = "peer"
        private const val KEY_PAIRED_AT = "paired_at"
        private const val CODE_TTL_MS = 10 * 60_000L

        @Volatile
        private var instance: PairingManager? = null

        fun get(context: Context): PairingManager =
            instance ?: synchronized(this) {
                instance ?: PairingManager(context).also { instance = it }
            }
    }
}

/** Serialises a family snapshot for diagnostics in Settings. */
fun PairingSnapshot.describe(): String = JSONObject()
    .put("role", role.name)
    .put("paired", paired)
    .put("peer", peerLabel ?: "")
    .put("pairedAt", pairedAt)
    .toString()
