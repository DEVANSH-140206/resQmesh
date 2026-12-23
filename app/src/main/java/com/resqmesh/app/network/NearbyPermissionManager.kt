package com.resqmesh.app.network

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * Manages runtime permissions required for Google Nearby Connections across
 * Android 6 (API 23) through Android 17 (API 37).
 *
 * Implements granular, OS-specific permission requirements:
 * - Android 13+ (API 33-37): BLUETOOTH_SCAN, BLUETOOTH_ADVERTISE, BLUETOOTH_CONNECT, NEARBY_WIFI_DEVICES.
 *   (Location permission NOT required when neverForLocation flag is present).
 * - Android 12 & 12L (API 31-32): BLUETOOTH_SCAN, BLUETOOTH_ADVERTISE, BLUETOOTH_CONNECT, ACCESS_FINE_LOCATION.
 * - Android 6 to 11 (API 23-30): ACCESS_FINE_LOCATION.
 */
object NearbyPermissionManager {

    /**
     * Returns the array of runtime permissions required for Nearby Connections on the current OS version.
     */
    fun getRequiredPermissions(apiLevel: Int = Build.VERSION.SDK_INT): Array<String> {
        return when {
            apiLevel >= Build.VERSION_CODES.TIRAMISU -> { // API 33+
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.NEARBY_WIFI_DEVICES
                )
            }
            apiLevel >= Build.VERSION_CODES.S -> { // API 31-32
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.ACCESS_FINE_LOCATION
                )
            }
            else -> { // API 23-30
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION
                )
            }
        }
    }

    /**
     * Checks if all required permissions are currently granted.
     */
    fun hasAllPermissions(context: Context): Boolean {
        return getMissingPermissions(context).isEmpty()
    }

    /**
     * Returns the list of missing permissions for the current device.
     */
    fun getMissingPermissions(context: Context): List<String> {
        val required = getRequiredPermissions()
        return required.filter { permission ->
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * Provides a clear human-readable rationale for each requested permission.
     */
    fun getPermissionRationale(permission: String): String {
        return when (permission) {
            Manifest.permission.BLUETOOTH_SCAN ->
                "Bluetooth scanning is required to discover nearby emergency mesh devices."
            Manifest.permission.BLUETOOTH_ADVERTISE ->
                "Bluetooth advertising is required so other emergency mesh devices can find your phone."
            Manifest.permission.BLUETOOTH_CONNECT ->
                "Bluetooth connection is required to transmit emergency alerts directly to peer devices."
            Manifest.permission.NEARBY_WIFI_DEVICES ->
                "Nearby Wi-Fi access is required to establish peer-to-peer data links without internet access."
            Manifest.permission.ACCESS_FINE_LOCATION ->
                "Location access is required by Android 12 and below to perform local hardware scans for nearby peers."
            else -> "This permission is needed for peer-to-peer emergency communication."
        }
    }

    /**
     * Checks if a permission has been permanently denied ("Don't ask again").
     */
    fun isPermanentlyDenied(activity: Activity, permission: String): Boolean {
        val isGranted = ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED
        if (isGranted) return false

        // shouldShowRequestPermissionRationale returns false if the user checked "Don't ask again"
        // or if the permission hasn't been requested yet.
        return !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
    }
}
