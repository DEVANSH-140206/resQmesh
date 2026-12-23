package com.resqmesh.app.network

import android.Manifest
import android.os.Build
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyPermissionManagerTest {

    @Test
    fun api33AndHigher_requiresBluetoothScanAdvertiseConnectAndNearbyWifi() {
        val permissions = NearbyPermissionManager.getRequiredPermissions(Build.VERSION_CODES.TIRAMISU)

        assertTrue(permissions.contains(Manifest.permission.BLUETOOTH_SCAN))
        assertTrue(permissions.contains(Manifest.permission.BLUETOOTH_ADVERTISE))
        assertTrue(permissions.contains(Manifest.permission.BLUETOOTH_CONNECT))
        assertTrue(permissions.contains(Manifest.permission.NEARBY_WIFI_DEVICES))
        // Location not required on API 33+ when neverForLocation flag is present
        assertFalse(permissions.contains(Manifest.permission.ACCESS_FINE_LOCATION))
    }

    @Test
    fun api31And32_requiresBluetoothPermissionsAndFineLocation() {
        val permissions = NearbyPermissionManager.getRequiredPermissions(Build.VERSION_CODES.S)

        assertTrue(permissions.contains(Manifest.permission.BLUETOOTH_SCAN))
        assertTrue(permissions.contains(Manifest.permission.BLUETOOTH_ADVERTISE))
        assertTrue(permissions.contains(Manifest.permission.BLUETOOTH_CONNECT))
        assertTrue(permissions.contains(Manifest.permission.ACCESS_FINE_LOCATION))
        assertFalse(permissions.contains(Manifest.permission.NEARBY_WIFI_DEVICES))
    }

    @Test
    fun api30AndLower_requiresFineLocation() {
        val permissions = NearbyPermissionManager.getRequiredPermissions(Build.VERSION_CODES.Q)

        assertTrue(permissions.contains(Manifest.permission.ACCESS_FINE_LOCATION))
        assertFalse(permissions.contains(Manifest.permission.BLUETOOTH_SCAN))
        assertFalse(permissions.contains(Manifest.permission.NEARBY_WIFI_DEVICES))
    }

    @Test
    fun permissionRationales_areDescriptiveAndNonNull() {
        val perms = listOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.NEARBY_WIFI_DEVICES,
            Manifest.permission.ACCESS_FINE_LOCATION
        )

        for (perm in perms) {
            val rationale = NearbyPermissionManager.getPermissionRationale(perm)
            assertTrue(rationale.isNotBlank())
        }
    }

    @Test
    fun changeWifiStateAndAccessWifiState_areNotIncludedInRuntimePermissions() {
        val allPermissions = listOf(
            NearbyPermissionManager.getRequiredPermissions(Build.VERSION_CODES.TIRAMISU),
            NearbyPermissionManager.getRequiredPermissions(Build.VERSION_CODES.S),
            NearbyPermissionManager.getRequiredPermissions(Build.VERSION_CODES.Q)
        )
        for (perms in allPermissions) {
            assertFalse(perms.contains("android.permission.CHANGE_WIFI_STATE"))
            assertFalse(perms.contains("android.permission.ACCESS_WIFI_STATE"))
        }
    }

    @Test
    fun deviceLocationHelper_formatsUnavailableCoordinatesCorrectlyWithoutFaking() {
        val result = com.resqmesh.app.ui.util.DeviceLocationHelper.formatCoordinates(null)
        assertTrue(result.contains("Location Unavailable"))
    }

    @Test
    fun deviceLocationHelper_formatsValidCoordinatesCorrectly() {
        val coords = com.resqmesh.app.domain.model.Coordinates.createOrNull(28.6139, 77.2090)
        val result = com.resqmesh.app.ui.util.DeviceLocationHelper.formatCoordinates(coords)
        assertTrue(result.contains("28.6139"))
        assertTrue(result.contains("77.2090"))
    }
}
