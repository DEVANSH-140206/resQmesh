package com.resqmesh.app.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.resqmesh.app.MainActivity
import com.resqmesh.app.ResQMeshApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground service maintaining active Nearby Connections P2P mesh discovery, advertising,
 * and queue flushing while the app is open or backgrounded.
 *
 * Note: Android OEM restrictions or user force-stop will halt background execution as enforced
 * by the operating system.
 */
class MeshForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("Mesh radio initializing...")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            // Android 12+/14+ may block foreground service start from restricted states
            android.util.Log.e(TAG, "startForeground failed: ${t.message}", t)
            stopSelf()
            return START_NOT_STICKY
        }

        val app = application as? ResQMeshApplication ?: return START_NOT_STICKY
        app.relay.start()

        serviceScope.launch {
            if (NearbyPermissionManager.hasAllPermissions(this@MeshForegroundService)) {
                val adStarted = app.connectionManager.startAdvertising()
                val discStarted = app.connectionManager.startDiscovery()
                app.bluetoothTransport.start()
                android.util.Log.i(
                    TAG,
                    "Service startup: advertisingStarted=$adStarted, discoveryStarted=$discStarted, btTransportStarted=true, lastError=${app.connectionManager.connectionState.value.lastErrorMessage}"
                )

                // Periodic location exchange over Bluetooth mesh (every 15 seconds)
                while (kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]?.isActive == true) {
                    kotlinx.coroutines.delay(15_000L)
                    val loc = com.resqmesh.app.ui.util.DeviceLocationHelper.getLastKnownCoordinates(this@MeshForegroundService)
                    if (loc != null) {
                        val endpointName = NearbyNodeIdManager.getOrCreateEndpointName(this@MeshForegroundService)
                        val update = PeerLocationUpdate(
                            nodeId = endpointName,
                            latitude = loc.latitude,
                            longitude = loc.longitude
                        )
                        app.bluetoothTransport.sendLocationUpdate(update)
                    }
                }
            } else {
                android.util.Log.w(TAG, "Cannot start advertising/discovery: permissions not granted.")
            }
        }

        serviceScope.launch {
            app.connectionManager.connectionState.collectLatest { state ->
                val statusText = when {
                    state.connectedEndpoints.isNotEmpty() ->
                        "Connected to ${state.connectedEndpoints.size} mesh peer(s)"
                    state.isAdvertising || state.isDiscovering ->
                        "Scanning for nearby emergency peers..."
                    else ->
                        "Mesh standby"
                }
                val manager = getSystemService(NotificationManager::class.java)
                manager?.notify(NOTIFICATION_ID, buildNotification(statusText))
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        val app = application as? ResQMeshApplication
        app?.bluetoothTransport?.stop()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ResQMesh Offline Mesh Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps offline peer-to-peer emergency relay active"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ResQMesh Active")
            .setContentText(statusText)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val TAG = "MeshForegroundService"
        private const val CHANNEL_ID = "resqmesh_mesh_channel"
        private const val NOTIFICATION_ID = 4101
        private const val ACTION_STOP = "com.resqmesh.app.action.STOP_MESH_SERVICE"

        fun startIfPermitted(context: Context) {
            if (!NearbyPermissionManager.hasAllPermissions(context)) {
                android.util.Log.d(TAG, "startIfPermitted skipped: missing permissions")
                return
            }
            val intent = Intent(context, MeshForegroundService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
                android.util.Log.d(TAG, "startForegroundService invoked successfully")
            } catch (t: Throwable) {
                // Foreground service start denied by system policy; in-process relay still runs while open
                android.util.Log.e(TAG, "startForegroundService failed: ${t.message}", t)
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, MeshForegroundService::class.java))
            } catch (_: Throwable) {
            }
        }
    }
}
