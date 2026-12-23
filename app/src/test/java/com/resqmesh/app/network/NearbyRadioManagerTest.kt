package com.resqmesh.app.network

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class NearbyRadioManagerTest {

    @Test
    fun checkRadioStatus_succeedsUnderNormalContext() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val status = NearbyRadioManager.checkRadioStatus(context)

        // Verifies checkRadioStatus completes normally without crashing
        assertTrue(status.warnings.isNotEmpty() || status.blockers.isNotEmpty() || status.isReady)
    }

    @Test
    fun checkRadioStatus_catchesSecurityExceptionGracefully() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        // Simulate context whose WIFI_SERVICE access throws SecurityException
        val securityExceptionContext = object : ContextWrapper(baseContext) {
            override fun getApplicationContext(): Context = this

            override fun getSystemService(name: String): Any? {
                if (name == Context.WIFI_SERVICE) {
                    throw SecurityException("Simulated permission denial for Wi-Fi on Android 16")
                }
                return super.getSystemService(name)
            }
        }

        val status = NearbyRadioManager.checkRadioStatus(securityExceptionContext)

        // Must not crash, Wi-Fi must be marked unavailable
        assertFalse("Wi-Fi must be marked unavailable when SecurityException is caught", status.isWifiAvailable)
        assertFalse("Wi-Fi must be reported as not enabled when unavailable", status.isWifiEnabled)
        assertTrue(
            "Warnings must inform user that Wi-Fi status is unavailable",
            status.warnings.any { it.contains("Wi-Fi status is unavailable") }
        )
    }

    @Test
    fun androidManifest_declaresAccessWifiStateWithoutMaxSdkVersion() {
        val manifestFile = File("src/main/AndroidManifest.xml")
        assertTrue("AndroidManifest.xml must exist", manifestFile.exists())
        val content = manifestFile.readText()

        assertTrue(
            "ACCESS_WIFI_STATE must be declared",
            content.contains("android.permission.ACCESS_WIFI_STATE")
        )

        // Ensure ACCESS_WIFI_STATE does not have maxSdkVersion="32"
        val regex = Regex("""<uses-permission[^>]*android:name="android\.permission\.ACCESS_WIFI_STATE"[^>]*android:maxSdkVersion""")
        assertFalse(
            "ACCESS_WIFI_STATE must NOT have maxSdkVersion restriction",
            regex.containsMatchIn(content)
        )
    }

    @Test
    fun checkRadioStatus_handlesBluetoothSecurityExceptionWithoutFalseTurnedOffBlocker() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        val bluetoothSecurityExceptionContext = object : ContextWrapper(baseContext) {
            override fun getApplicationContext(): Context = this

            override fun getSystemService(name: String): Any? {
                if (name == Context.BLUETOOTH_SERVICE) {
                    throw SecurityException("Need BLUETOOTH_CONNECT permission to access adapter")
                }
                return super.getSystemService(name)
            }
        }

        val status = NearbyRadioManager.checkRadioStatus(bluetoothSecurityExceptionContext)

        assertTrue("isBluetoothPermissionDenied must be true", status.isBluetoothPermissionDenied)
        assertFalse(
            "Must NOT report false 'Bluetooth is turned off' blocker when permission was denied",
            status.blockers.any { it.contains("Bluetooth is turned off") }
        )
        assertTrue(
            "Must report permission blocker instead",
            status.blockers.any { it.contains("Bluetooth permission required") }
        )
    }
}
