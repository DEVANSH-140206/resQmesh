package com.resqmesh.app.network

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings

/**
 * Diagnostics and user-facing state of device radios (Bluetooth, Wi-Fi, Location).
 *
 * Enforces 2026 Google Nearby Connections guidelines:
 * Applications must verify required radios are enabled and prompt users to enable them manually.
 * Radios must never be silently assumed or programmatically toggled without user awareness.
 */
object NearbyRadioManager {

    data class RadioStatus(
        val isBluetoothEnabled: Boolean,
        val isWifiEnabled: Boolean,
        val isLocationEnabled: Boolean,
        val isReady: Boolean,
        val blockers: List<String>,
        val warnings: List<String>,
        val isWifiAvailable: Boolean = true,
        val isBluetoothPermissionDenied: Boolean = false
    )

    private const val TAG = "NearbyRadioManager"

    /**
     * Inspects device radio states and produces a comprehensive diagnostic [RadioStatus].
     * Never throws [SecurityException] or runtime errors if permissions are restricted.
     */
    fun checkRadioStatus(context: Context): RadioStatus {
        val appContext = context.applicationContext

        // 1. Bluetooth Check
        var bluetoothPermissionDenied = false
        var bluetoothQueryFailed = false
        val isBluetoothEnabled = try {
            val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val bluetoothAdapter = bluetoothManager?.adapter ?: @Suppress("DEPRECATION") BluetoothAdapter.getDefaultAdapter()
            if (bluetoothAdapter == null) {
                bluetoothQueryFailed = true
                android.util.Log.w(TAG, "BluetoothAdapter is null on this device.")
                false
            } else {
                bluetoothAdapter.isEnabled
            }
        } catch (e: SecurityException) {
            bluetoothPermissionDenied = true
            android.util.Log.w(TAG, "SecurityException checking Bluetooth state (missing BLUETOOTH_CONNECT permission): ${e.message}")
            false
        } catch (t: Throwable) {
            bluetoothQueryFailed = true
            android.util.Log.w(TAG, "Unexpected error checking Bluetooth state: ${t.message}", t)
            false
        }

        // 2. Wi-Fi Check (safely guarded against SecurityException on Android 13+)
        var isWifiAvailable = true
        val isWifiEnabled = try {
            val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifiManager != null) {
                wifiManager.isWifiEnabled
            } else {
                isWifiAvailable = false
                false
            }
        } catch (e: SecurityException) {
            isWifiAvailable = false
            android.util.Log.w(TAG, "SecurityException checking Wi-Fi state: ${e.message}")
            false
        } catch (t: Throwable) {
            isWifiAvailable = false
            android.util.Log.w(TAG, "Unexpected error checking Wi-Fi state: ${t.message}", t)
            false
        }

        // 3. Location Services Check
        val isLocationEnabled = try {
            val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                locationManager?.isLocationEnabled == true
            } else {
                @Suppress("DEPRECATION")
                locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                    locationManager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
            }
        } catch (e: SecurityException) {
            android.util.Log.w(TAG, "SecurityException checking Location state: ${e.message}")
            false
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "Unexpected error checking Location state: ${t.message}", t)
            false
        }

        val blockers = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (bluetoothPermissionDenied) {
            blockers.add("Bluetooth permission required to access Bluetooth state.")
        } else if (bluetoothQueryFailed) {
            warnings.add("Unable to query Bluetooth state directly. Peer discovery will attempt activation.")
        } else if (!isBluetoothEnabled) {
            blockers.add("Bluetooth is turned off. Nearby peer discovery requires Bluetooth.")
        }

        // On Android 12 and below, system location services must be ON for Bluetooth LE / Wi-Fi peer discovery
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
            if (!isLocationEnabled) {
                blockers.add("Location Services are turned off. Android 12 and below requires Location for peer discovery.")
            }
        } else {
            if (!isLocationEnabled) {
                warnings.add("Location Services are off. While not strictly required for BLE on Android 13+, GPS is recommended for SOS coordinate tagging.")
            }
        }

        if (!isWifiAvailable) {
            warnings.add("Wi-Fi status is unavailable (permission restricted). Peer connectivity will prioritize available radios.")
        } else if (!isWifiEnabled) {
            warnings.add("Wi-Fi is turned off. High-bandwidth peer links will rely solely on Bluetooth.")
        }

        val isReady = blockers.isEmpty()

        return RadioStatus(
            isBluetoothEnabled = isBluetoothEnabled,
            isWifiEnabled = isWifiEnabled,
            isLocationEnabled = isLocationEnabled,
            isReady = isReady,
            blockers = blockers,
            warnings = warnings,
            isWifiAvailable = isWifiAvailable,
            isBluetoothPermissionDenied = bluetoothPermissionDenied
        )
    }

    /**
     * Returns an [Intent] prompting the user to enable Bluetooth.
     */
    fun createEnableBluetoothIntent(): Intent {
        return Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
    }

    /**
     * Returns an [Intent] opening System Location Settings.
     */
    fun createEnableLocationIntent(): Intent {
        return Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
    }

    /**
     * Returns an [Intent] opening System Wi-Fi Settings.
     */
    fun createEnableWifiIntent(): Intent {
        return Intent(Settings.ACTION_WIFI_SETTINGS)
    }

    /**
     * Returns an [Intent] opening App Details in System Settings (for permanent permission grants).
     */
    fun createAppSettingsIntent(packageName: String): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
    }
}
