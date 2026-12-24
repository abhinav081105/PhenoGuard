package com.phenoguard.app.remote.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.phenoguard.app.data.local.settings.LocationSharing
import java.util.concurrent.Executor
import org.json.JSONObject

/**
 * Reads a single location fix with the platform [LocationManager].
 *
 * Deliberately avoids Play Services: the app already carries no Google location
 * dependency, and one fix on demand is enough for a "where is my child now"
 * card. Callers decide how often to ask.
 */
object ChildLocationProvider {

    data class Fix(
        val latitude: Double,
        val longitude: Double,
        val accuracyMeters: Float,
        val timestamp: Long,
        val provider: String
    ) {
        fun toJson(): String = JSONObject()
            .put("lat", latitude)
            .put("lng", longitude)
            .put("acc", accuracyMeters.toDouble())
            .put("ts", timestamp)
            .put("provider", provider)
            .toString()

        companion object {
            fun fromJson(raw: String): Fix? = runCatching {
                val json = JSONObject(raw)
                Fix(
                    latitude = json.getDouble("lat"),
                    longitude = json.getDouble("lng"),
                    accuracyMeters = json.optDouble("acc", 0.0).toFloat(),
                    timestamp = json.optLong("ts", 0L),
                    provider = json.optString("provider", "")
                )
            }.getOrNull()
        }
    }

    fun hasPermission(context: Context): Boolean = LocationSharing.hasPermission(context)

    private fun manager(context: Context): LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    /** Best available provider that is currently enabled. */
    private fun provider(manager: LocationManager): String? = when {
        manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
        manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
        manager.isProviderEnabled(LocationManager.PASSIVE_PROVIDER) -> LocationManager.PASSIVE_PROVIDER
        else -> null
    }

    /**
     * Asks for one fix. [onResult] may be called with null when permission is
     * missing, no provider is enabled, or the request times out.
     */
    fun requestFix(context: Context, onResult: (Fix?) -> Unit) {
        if (!hasPermission(context)) {
            onResult(null)
            return
        }
        val manager = manager(context) ?: run {
            onResult(null)
            return
        }
        val activeProvider = provider(manager) ?: run {
            onResult(null)
            return
        }

        // A recent last-known fix avoids waking the GPS for nothing.
        val lastKnown = runCatching {
            manager.getLastKnownLocation(activeProvider)
        }.getOrNull()
        if (lastKnown != null && System.currentTimeMillis() - lastKnown.time < 2 * 60_000L) {
            onResult(lastKnown.toFix(activeProvider))
            return
        }

        val executor = Executor { it.run() }
        runCatching {
            if (BuildCheck.atLeastS()) {
                @Suppress("MissingPermission")
                LocationManagerCompat.getCurrentLocation(
                    manager,
                    activeProvider,
                    null,
                    executor
                ) { location: Location? ->
                    onResult(location?.toFix(activeProvider))
                }
            } else {
                @Suppress("MissingPermission", "DEPRECATION")
                manager.requestSingleUpdate(activeProvider, { location: Location ->
                    onResult(location.toFix(activeProvider))
                }, Looper.getMainLooper())
            }
        }.onFailure { onResult(lastKnown?.toFix(activeProvider)) }
    }

    private fun Location.toFix(providerName: String) = Fix(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = if (hasAccuracy()) accuracy else 0f,
        timestamp = time,
        provider = providerName
    )
}

private object BuildCheck {
    fun atLeastS(): Boolean = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
}
