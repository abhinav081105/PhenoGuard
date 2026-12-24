package com.phenoguard.app.remote.cloud

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.local.sync.CloudOutbox
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.security.MessageDigest

/**
 * Online transport for the paired family.
 *
 * Path is derived from the pairing family key, so only the two paired devices
 * can find each other. Values are written with anonymous Firebase auth.
 *
 *   families/{familyId}/child/state      ← child pushes usage + session
 *   families/{familyId}/child/commands   ← parent pushes control commands
 */
object CloudFamily {

    /**
     * Leave blank to use the default instance from google-services.json.
     * If the Realtime Database was created in a non-default region, paste its
     * URL here, e.g. "https://phenogaurd-default-rtdb.asia-southeast1.firebasedatabase.app".
     */
    private const val DB_URL = "https://phenogaurd-default-rtdb.firebaseio.com"

    private var persistenceReady = false

    private fun db(): FirebaseDatabase {
        val instance =
            if (DB_URL.isBlank()) FirebaseDatabase.getInstance() else FirebaseDatabase.getInstance(DB_URL)
        // Firebase's own disk cache keeps writes alive across process death;
        // the explicit outbox below covers the gap while there is no network.
        if (!persistenceReady) {
            runCatching { instance.setPersistenceEnabled(true) }
            persistenceReady = true
        }
        return instance
    }

    /** Connectivity gate used by the outbox (module 6.2). */
    fun isOnline(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } else {
            @Suppress("DEPRECATION")
            cm.activeNetworkInfo?.isConnected == true
        }
    }.getOrDefault(false)

    private fun familyId(key: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(32)
    }

    private fun childRef(context: Context): DatabaseReference? {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired) return null
        val key = snap.familyKey ?: return null
        return runCatching {
            db().getReference("families/${familyId(key)}/child")
        }.getOrNull()
    }

    /**
     * Firebase's first call does real work (disk, config, auth handshake).
     * Doing it on the caller's thread froze the UI when the Child tab opened.
     * Rule: the *flows* run on [Dispatchers.IO] (see `flowOn` below) and the
     * *publishers* run on [worker], so no Firebase call ever touches the main
     * thread.
     */
    private val worker: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "phenoguard-cloud").apply { isDaemon = true }
        }

    private fun onWorker(block: () -> Unit) {
        runCatching { worker.execute(block) }
    }

    /**
     * Firebase's first call does real work (disk, config, auth handshake), and
     * doing it on the caller's thread froze the UI the first time the Child tab
     * opened. Every entry point therefore hops to [worker] first, including the
     * auth completion callback.
     */
    fun ensureAuth(attempt: Int = 0, onReady: () -> Unit) {
        onWorker {
            val auth = runCatching { FirebaseAuth.getInstance() }.getOrNull() ?: return@onWorker
            if (auth.currentUser != null) {
                onReady()
                return@onWorker
            }
            runCatching {
                auth.signInAnonymously().addOnCompleteListener(worker) { task ->
                    if (task.isSuccessful) {
                        onReady()
                    } else {
                        android.util.Log.w(
                            "CloudFamily", "Anon auth failed (attempt $attempt)", task.exception
                        )
                        if (attempt < 5) {
                            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                ensureAuth(attempt + 1, onReady)
                            }, 8_000L)
                        }
                    }
                }
            }
        }
    }

    fun childId(context: Context): String {
        val prefs = context.getSharedPreferences("phenoguard_cloud", Context.MODE_PRIVATE)
        var id = prefs.getString("child_id", null)
        if (id == null) {
            id = java.util.UUID.randomUUID().toString()
            prefs.edit().putString("child_id", id).apply()
        }
        return id
    }

    /** Child → cloud: live usage / session snapshot. Buffered while offline. */
    fun publishChildState(context: Context, stateJson: String) {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.CHILD) return
        if (!isOnline(context)) {
            CloudOutbox.enqueue(context, "state", stateJson)
            return
        }
        ensureAuth {
            runCatching {
                childRef(context)?.child("state")?.setValue(stateJson)
                    ?.addOnSuccessListener { CloudOutbox.ack(context, "state") }
                    ?.addOnFailureListener { CloudOutbox.enqueue(context, "state", stateJson) }
            }.onFailure {
                CloudOutbox.enqueue(context, "state", stateJson)
                android.util.Log.w("CloudFamily", "publish state failed", it)
            }
        }
    }

    /** Child → cloud: full usage report so the parent's Family tab can rank it. */
    fun publishChildReport(context: Context, reportJson: String) {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.CHILD) return
        if (!isOnline(context)) {
            CloudOutbox.enqueue(context, "report", reportJson)
            return
        }
        ensureAuth {
            runCatching {
                childRef(context)?.child("report")?.setValue(reportJson)
                    ?.addOnSuccessListener { CloudOutbox.ack(context, "report") }
                    ?.addOnFailureListener { CloudOutbox.enqueue(context, "report", reportJson) }
            }.onFailure { CloudOutbox.enqueue(context, "report", reportJson) }
        }
    }

    /** Child → cloud: immediate, detailed alert (restricted app / install / verdict). */
    fun publishChildAlert(context: Context, alertJson: String, outboxKey: String? = null) {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.CHILD) return
        val key = outboxKey ?: "alert:${System.currentTimeMillis()}:${(Math.random() * 1e6).toInt()}"
        if (!isOnline(context)) {
            CloudOutbox.enqueue(context, key, alertJson)
            return
        }
        ensureAuth {
            runCatching {
                childRef(context)?.child("alerts")?.push()?.setValue(alertJson)
                    ?.addOnSuccessListener { CloudOutbox.ack(context, key) }
                    ?.addOnFailureListener { CloudOutbox.enqueue(context, key, alertJson) }
            }.onFailure { CloudOutbox.enqueue(context, key, alertJson) }
        }
    }

    /** Re-sends whatever the offline buffer kept after connectivity returns. */
    fun flushOutbox(context: Context) {
        CloudOutbox.drain(context) { key, payload ->
            when {
                key == "state" -> publishChildState(context, payload)
                key == "report" -> publishChildReport(context, payload)
                key.startsWith("alert") -> publishChildAlert(context, payload, key)
            }
        }
    }

    /** Parent: stream of immediate child safety events. */
    fun listenChildAlerts(context: Context): Flow<String> = callbackFlow {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.PARENT) {
            close()
            return@callbackFlow
        }
        var ref: DatabaseReference? = null
        var listener: ValueEventListener? = null
        val seen = mutableSetOf<String>()
        ensureAuth {
            ref = runCatching { childRef(context)?.child("alerts") }.getOrNull()
            listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    for (child in snapshot.children) {
                        val v = runCatching { child.getValue(String::class.java) }.getOrNull()
                            ?: continue
                        // A ValueEventListener re-delivers the whole node on reconnect.
                        if (!seen.add(child.key ?: v)) continue
                        trySend(v)
                    }
                }

                override fun onCancelled(error: DatabaseError) {}
            }
            ref?.addValueEventListener(listener!!)
        }
        awaitClose { listener?.let { ref?.removeEventListener(it) } }
    }

    /** Parent: stream of the child's shared usage reports. */
    fun listenChildReport(context: Context): Flow<String> = callbackFlow {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.PARENT) {
            close()
            return@callbackFlow
        }
        var ref: DatabaseReference? = null
        var listener: ValueEventListener? = null
        ensureAuth {
            ref = runCatching { childRef(context)?.child("report") }.getOrNull()
            listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val v = runCatching { snapshot.getValue(String::class.java) }.getOrNull() ?: return
                    trySend(v)
                }

                override fun onCancelled(error: DatabaseError) {}
            }
            ref?.addValueEventListener(listener!!)
        }
        awaitClose { listener?.let { ref?.removeEventListener(it) } }
    }

    /** Child → cloud: latest location fix while the child has sharing switched on. */
    fun publishChildLocation(context: Context, fixJson: String) {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.CHILD) return
        ensureAuth {
            runCatching { childRef(context)?.child("location")?.setValue(fixJson) }
                .onFailure { android.util.Log.w("CloudFamily", "publish location failed", it) }
        }
    }

    /** Child → cloud: sharing switched off, so the parent must not show a stale pin. */
    fun clearChildLocation(context: Context) {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.CHILD) return
        ensureAuth {
            runCatching { childRef(context)?.child("location")?.removeValue() }
        }
    }

    /** Parent: stream of the child's location fixes. */
    fun listenChildLocation(context: Context): Flow<String> = callbackFlow {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.PARENT) {
            close()
            return@callbackFlow
        }
        var ref: DatabaseReference? = null
        var listener: ValueEventListener? = null
        ensureAuth {
            ref = runCatching { childRef(context)?.child("location") }.getOrNull()
            listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val v = runCatching { snapshot.getValue(String::class.java) }.getOrNull()
                        ?: return
                    trySend(v)
                }

                override fun onCancelled(error: DatabaseError) {}
            }
            ref?.addValueEventListener(listener!!)
        }
        awaitClose { listener?.let { ref?.removeEventListener(it) } }
    }

    /** Parent → cloud: one of LOCK_NOW / SET_DAILY_LIMIT / START_SESSION / END_SESSION. */
    fun sendCommand(context: Context, cmd: String, payloadJson: String = "{}") {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.PARENT) return
        ensureAuth {
            runCatching {
                val ref = childRef(context)?.child("commands")?.push() ?: return@runCatching
                ref.setValue(
                    org.json.JSONObject()
                        .put("cmd", cmd)
                        .put("p", payloadJson)
                        .put("ts", System.currentTimeMillis())
                        .toString()
                )
            }
        }
    }

    /** Child: stream of commands written by the parent. */
    fun listenCommands(context: Context): Flow<String> = callbackFlow {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.CHILD) {
            close()
            return@callbackFlow
        }
        var ref: DatabaseReference? = null
        var listener: ValueEventListener? = null
        ensureAuth {
            ref = runCatching { childRef(context)?.child("commands") }.getOrNull()
            listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    for (s in snapshot.children) {
                        val v = runCatching { s.getValue(String::class.java) }.getOrNull() ?: continue
                        trySend(v)
                        runCatching { s.ref.removeValue() }
                    }
                }

                override fun onCancelled(error: DatabaseError) {}
            }
            ref?.addValueEventListener(listener!!)
        }
        awaitClose { listener?.let { ref?.removeEventListener(it) } }
    }

    /** Parent: stream of the child's live state. */
    fun listenChildState(context: Context): Flow<String> = callbackFlow {
        val snap = PairingManager.get(context).snapshot()
        if (!snap.paired || snap.role != PairingRole.PARENT) {
            close()
            return@callbackFlow
        }
        var ref: DatabaseReference? = null
        var listener: ValueEventListener? = null
        ensureAuth {
            ref = runCatching { childRef(context)?.child("state") }.getOrNull()
            listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val v = runCatching { snapshot.getValue(String::class.java) }.getOrNull() ?: return
                    trySend(v)
                }

                override fun onCancelled(error: DatabaseError) {}
            }
            ref?.addValueEventListener(listener!!)
        }
        awaitClose { listener?.let { ref?.removeEventListener(it) } }
    }
}
