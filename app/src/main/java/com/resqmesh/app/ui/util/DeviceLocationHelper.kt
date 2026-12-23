package com.resqmesh.app.ui.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.resqmesh.app.domain.model.Coordinates

/**
 * Utility to safely query current/last known device coordinates for emergency broadcasts.
 *
 * CRITICAL RULE:
 * Never invents or fakes GPS coordinates. If permissions are missing, location services
 * are disabled, or no hardware fix is available, returns `null` so the UI and payload
 * explicitly reflect the unlocated state.
 */
object DeviceLocationHelper {

    fun hasLocationPermission(context: Context): Boolean {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        return fineGranted || coarseGranted
    }

    @SuppressLint("MissingPermission")
    fun getLastKnownCoordinates(context: Context): Coordinates? {
        if (!hasLocationPermission(context)) return null

        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null

        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )

        var bestLocation: Location? = null

        for (provider in providers) {
            try {
                if (locationManager.isProviderEnabled(provider)) {
                    val loc = locationManager.getLastKnownLocation(provider) ?: continue
                    if (bestLocation == null || loc.time > bestLocation.time) {
                        bestLocation = loc
                    }
                }
            } catch (_: SecurityException) {
                // Permission revoked mid-check
            } catch (_: IllegalArgumentException) {
                // Provider unsupported on hardware
            }
        }

        return bestLocation?.let { loc ->
            Coordinates.createOrNull(loc.latitude, loc.longitude)
        }
    }

    fun formatCoordinates(coordinates: Coordinates?): String {
        return if (coordinates != null) {
            val latDir = if (coordinates.latitude >= 0) "N" else "S"
            val lngDir = if (coordinates.longitude >= 0) "E" else "W"
            String.format(
                java.util.Locale.US,
                "%.4f° %s, %.4f° %s",
                Math.abs(coordinates.latitude),
                latDir,
                Math.abs(coordinates.longitude),
                lngDir
            )
        } else {
            "Location Unavailable (No GPS Fix)"
        }
    }
}
