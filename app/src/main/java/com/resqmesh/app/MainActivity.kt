package com.resqmesh.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.resqmesh.app.gateway.service.GatewayUploadManager
import com.resqmesh.app.network.MeshMessageRelay
import com.resqmesh.app.network.NearbyMeshTransport
import com.resqmesh.app.ui.ResQMeshApp
import com.resqmesh.app.ui.theme.ResQMeshTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var relay: MeshMessageRelay
    private lateinit var gatewayUploadManager: GatewayUploadManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as ResQMeshApplication
        gatewayUploadManager = app.gatewayUploadManager
        relay = app.relay

        setContent {
            ResQMeshTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ResQMeshApp(
                        relay = relay,
                        gatewayManager = gatewayUploadManager,
                        hopRepository = app.hopRepository
                    )
                }
            }
        }

        handleTriggerIntent(intent)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleTriggerIntent(intent)
    }

    private fun handleTriggerIntent(intent: android.content.Intent?) {
        if (intent?.getBooleanExtra("TRIGGER_SOS", false) == true) {
            val app = application as ResQMeshApplication
            val senderId = app.connectionManager.connectionState.value.localEndpointName
            CoroutineScope(Dispatchers.IO).launch {
                android.util.Log.i("ResQMeshSOS", "TRIGGER_INTENT_RECEIVED: Triggering emergency SOS broadcast")
                app.relay.createAndBroadcastSOS(
                    senderId = senderId.ifBlank { "Node-${android.os.Build.MODEL.take(6)}" },
                    emergencyType = com.resqmesh.app.domain.model.EmergencyType.SOS,
                    message = "EMERGENCY - Physical Bluetooth verification test",
                    priority = com.resqmesh.app.domain.model.EmergencyPriority.CRITICAL
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (::relay.isInitialized) {
            relay.start()
        }
    }

    override fun onResume() {
        super.onResume()
        if (com.resqmesh.app.network.NearbyPermissionManager.hasAllPermissions(this)) {
            com.resqmesh.app.network.MeshForegroundService.startIfPermitted(this)
        }
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing) {
            if (::relay.isInitialized) {
                relay.stop()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            if (::relay.isInitialized) {
                relay.stop()
                (relay.transport as? NearbyMeshTransport)?.connectionManager?.stopAll()
            }
        }
        // Databases and GatewayUploadManager are owned by ResQMeshApplication,
        // so they remain open and active for background WorkManager tasks across Activity recreation.
    }
}
