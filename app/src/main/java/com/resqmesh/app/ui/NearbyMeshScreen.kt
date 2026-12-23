package com.resqmesh.app.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.resqmesh.app.domain.engine.EmergencyMessageEngine
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.MessageRecord
import com.resqmesh.app.gateway.model.GatewayRole
import com.resqmesh.app.gateway.service.GatewayUploadManager
import com.resqmesh.app.network.GoogleNearbyConnectionsAdapter
import com.resqmesh.app.network.MeshMessageRelay
import com.resqmesh.app.network.NearbyConnectionManager
import com.resqmesh.app.network.NearbyConnectionState
import com.resqmesh.app.network.NearbyEndpoint
import com.resqmesh.app.network.NearbyMeshTransport
import com.resqmesh.app.network.NearbyPermissionManager
import com.resqmesh.app.network.NearbyRadioManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Functional testing screen for Google Nearby Connections transport layer.
 * Displays live device status, discovered/connected mesh peers, controls, and Room-persisted SOS alerts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbyMeshScreen(
    relay: MeshMessageRelay,
    gatewayManager: GatewayUploadManager? = relay.gatewayUploadManager,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val transport = relay.transport as? NearbyMeshTransport
    val connectionState by transport?.connectionState?.collectAsState()
        ?: remember { mutableStateOf(NearbyConnectionState()) }

    val records by relay.repository.observeRecords().collectAsState(initial = emptyList())

    var permissionsGranted by remember { mutableStateOf(NearbyPermissionManager.hasAllPermissions(context)) }
    var radioStatus by remember { mutableStateOf(NearbyRadioManager.checkRadioStatus(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        permissionsGranted = results.values.all { it }
        radioStatus = NearbyRadioManager.checkRadioStatus(context)
    }

    LaunchedEffect(Unit) {
        relay.start()
        permissionsGranted = NearbyPermissionManager.hasAllPermissions(context)
        radioStatus = NearbyRadioManager.checkRadioStatus(context)
    }

    DisposableEffect(Unit) {
        onDispose {
            // Screen disposal
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "ResQMesh Transport",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                        Text(
                            text = "Device: ${connectionState.localEndpointName.ifBlank { "Local-Node" }}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            )
        },
        modifier = modifier
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            // 1. Permission and Radio Readiness Card
            item {
                PermissionAndRadioCard(
                    permissionsGranted = permissionsGranted,
                    radioStatus = radioStatus,
                    onRequestPermissions = {
                        val missing = NearbyPermissionManager.getMissingPermissions(context).toTypedArray()
                        if (missing.isNotEmpty()) {
                            permissionLauncher.launch(missing)
                        } else {
                            permissionsGranted = true
                        }
                    },
                    onRefreshRadios = {
                        radioStatus = NearbyRadioManager.checkRadioStatus(context)
                        permissionsGranted = NearbyPermissionManager.hasAllPermissions(context)
                    }
                )
            }

            // 2. Gateway Role & Supabase Uplink Card
            if (gatewayManager != null) {
                item {
                    GatewayControlCard(
                        gatewayManager = gatewayManager,
                        onToggleRole = {
                            val current = gatewayManager.roleRepository.getRole()
                            val newRole = if (current == GatewayRole.NORMAL_NODE) {
                                GatewayRole.GATEWAY_NODE
                            } else {
                                GatewayRole.NORMAL_NODE
                            }
                            gatewayManager.roleRepository.setRole(newRole)
                        },
                        onSyncNow = {
                            scope.launch { gatewayManager.triggerUploadBatch() }
                        }
                    )
                }
            }

            // 3. Transport Advertising & Discovery Controls Card
            item {
                TransportControlsCard(
                    state = connectionState,
                    isReady = permissionsGranted && radioStatus.isReady,
                    onStartAdvertising = {
                        scope.launch { transport?.connectionManager?.startAdvertising() }
                    },
                    onStopAdvertising = {
                        transport?.connectionManager?.stopAdvertising()
                    },
                    onStartDiscovery = {
                        scope.launch { transport?.connectionManager?.startDiscovery() }
                    },
                    onStopDiscovery = {
                        transport?.connectionManager?.stopDiscovery()
                    },
                    onStopAll = {
                        transport?.connectionManager?.stopAll()
                    }
                )
            }

            // 4. Connected Peers Section
            item {
                SectionHeader(
                    title = "Connected Mesh Peers (${connectionState.connectedEndpoints.size})",
                    statusColor = if (connectionState.hasConnectedPeers) Color(0xFF2E7D32) else Color.Gray
                )
            }

            if (connectionState.connectedEndpoints.isEmpty()) {
                item {
                    EmptyListCard(text = "No peers currently connected. Start advertising and discovery to pair with another ResQMesh device.")
                }
            } else {
                items(connectionState.connectedEndpoints.values.toList(), key = { it.id }) { peer ->
                    PeerItemCard(
                        peer = peer,
                        isConnected = true,
                        onAction = {
                            transport?.connectionManager?.disconnectFromEndpoint(peer.id)
                        },
                        actionLabel = "Disconnect"
                    )
                }
            }

            // 4. Discovered Nearby Devices Section
            item {
                SectionHeader(
                    title = "Discovered Nearby Devices (${connectionState.discoveredEndpoints.size})",
                    statusColor = if (connectionState.discoveredEndpoints.isNotEmpty()) Color(0xFF1976D2) else Color.Gray
                )
            }

            if (connectionState.discoveredEndpoints.isEmpty()) {
                item {
                    EmptyListCard(text = "No nearby devices discovered yet. Ensure discovery is running.")
                }
            } else {
                items(connectionState.discoveredEndpoints.values.toList(), key = { it.id }) { peer ->
                    PeerItemCard(
                        peer = peer,
                        isConnected = false,
                        onAction = {
                            scope.launch {
                                transport?.connectionManager?.requestConnection(peer.id)
                            }
                        },
                        actionLabel = "Connect"
                    )
                }
            }

            // 5. Send Test SOS Section
            item {
                SectionHeader(title = "Broadcast Test SOS", statusColor = Color(0xFFD32F2F))
            }

            item {
                SendSosTestCard(
                    connectedCount = connectionState.connectedEndpoints.size,
                    onSend = { type, text ->
                        scope.launch {
                            relay.createAndBroadcastSOS(
                                senderId = connectionState.localEndpointName.ifBlank { "node-local" },
                                emergencyType = type,
                                message = text,
                                priority = type.defaultPriority
                            )
                        }
                    }
                )
            }

            // 6. Emergency Message Log from Room
            item {
                SectionHeader(
                    title = "Room Database SOS Log (${records.size})",
                    statusColor = Color(0xFFE65100)
                )
            }

            if (records.isEmpty()) {
                item {
                    EmptyListCard(text = "No emergency records stored in database yet.")
                }
            } else {
                items(records, key = { it.message.messageId }) { record ->
                    MessageRecordCard(record = record)
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, statusColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(statusColor, CircleShape)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun PermissionAndRadioCard(
    permissionsGranted: Boolean,
    radioStatus: NearbyRadioManager.RadioStatus,
    onRequestPermissions: () -> Unit,
    onRefreshRadios: () -> Unit
) {
    val context = LocalContext.current

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (permissionsGranted && radioStatus.isReady) {
                Color(0xFFE8F5E9)
            } else {
                Color(0xFFFFF3E0)
            }
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Device & Radio Readiness",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(modifier = Modifier.height(6.dp))

            // Permissions
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(isOk = permissionsGranted)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (permissionsGranted) "Permissions: All Granted" else "Permissions: Missing Required Permissions",
                    fontSize = 13.sp
                )
            }

            // Bluetooth
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(isOk = radioStatus.isBluetoothEnabled)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (radioStatus.isBluetoothEnabled) "Bluetooth: Enabled" else "Bluetooth: Disabled",
                    fontSize = 13.sp
                )
            }

            // Wi-Fi
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(isOk = radioStatus.isWifiEnabled)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = when {
                        !radioStatus.isWifiAvailable -> "Wi-Fi: Unavailable / Unknown"
                        radioStatus.isWifiEnabled -> "Wi-Fi: Enabled"
                        else -> "Wi-Fi: Disabled (Warning)"
                    },
                    fontSize = 13.sp
                )
            }

            // Location
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(isOk = radioStatus.isLocationEnabled)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (radioStatus.isLocationEnabled) "Location Services: Enabled" else "Location Services: Disabled",
                    fontSize = 13.sp
                )
            }

            if (radioStatus.blockers.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                radioStatus.blockers.forEach { blocker ->
                    Text(
                        text = "• $blocker",
                        fontSize = 12.sp,
                        color = Color(0xFFC62828),
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!permissionsGranted) {
                    Button(
                        onClick = onRequestPermissions,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2))
                    ) {
                        Text("Grant Permissions", fontSize = 12.sp)
                    }
                }

                if (!radioStatus.isBluetoothEnabled) {
                    OutlinedButton(
                        onClick = {
                            try {
                                context.startActivity(NearbyRadioManager.createEnableBluetoothIntent())
                            } catch (_: Exception) {
                                // Ignore
                            }
                        }
                    ) {
                        Text("Enable Bluetooth", fontSize = 12.sp)
                    }
                }

                OutlinedButton(onClick = onRefreshRadios) {
                    Text("Refresh Status", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun StatusDot(isOk: Boolean) {
    Box(
        modifier = Modifier
            .size(8.dp)
            .background(if (isOk) Color(0xFF2E7D32) else Color(0xFFC62828), CircleShape)
    )
}

@Composable
private fun TransportControlsCard(
    state: NearbyConnectionState,
    isReady: Boolean,
    onStartAdvertising: () -> Unit,
    onStopAdvertising: () -> Unit,
    onStartDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onStopAll: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Mesh Transport Controls",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(modifier = Modifier.height(8.dp))

            // Advertising
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Advertising", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        text = if (state.isAdvertising) "Broadcasting presence" else "Stopped",
                        fontSize = 12.sp,
                        color = if (state.isAdvertising) Color(0xFF2E7D32) else Color.Gray
                    )
                }
                if (state.isAdvertising) {
                    Button(
                        onClick = onStopAdvertising,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828))
                    ) {
                        Text("Stop", fontSize = 12.sp)
                    }
                } else {
                    Button(
                        onClick = onStartAdvertising,
                        enabled = isReady,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
                    ) {
                        Text("Advertise", fontSize = 12.sp)
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

            // Discovery
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Discovery", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        text = if (state.isDiscovering) "Scanning for peers..." else "Stopped",
                        fontSize = 12.sp,
                        color = if (state.isDiscovering) Color(0xFF1976D2) else Color.Gray
                    )
                }
                if (state.isDiscovering) {
                    Button(
                        onClick = onStopDiscovery,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828))
                    ) {
                        Text("Stop", fontSize = 12.sp)
                    }
                } else {
                    Button(
                        onClick = onStartDiscovery,
                        enabled = isReady,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2))
                    ) {
                        Text("Discover", fontSize = 12.sp)
                    }
                }
            }

            if (state.isAdvertising || state.isDiscovering || state.hasConnectedPeers) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onStopAll,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Stop All Sessions & Disconnect", fontSize = 12.sp, color = Color(0xFFC62828))
                }
            }

            if (state.lastErrorMessage != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = state.lastErrorMessage,
                    color = Color(0xFFC62828),
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun PeerItemCard(
    peer: NearbyEndpoint,
    isConnected: Boolean,
    onAction: () -> Unit,
    actionLabel: String
) {
    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isConnected) Color(0xFFE8F5E9) else Color(0xFFF5F5F5)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .padding(12.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = peer.name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(
                    text = "Endpoint ID: ${peer.id}",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color.Gray
                )
                if (peer.authenticationDigits != null) {
                    Text(
                        text = "Auth Digits: ${peer.authenticationDigits}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF1565C0)
                    )
                }
            }

            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isConnected) Color(0xFFC62828) else Color(0xFF1976D2)
                )
            ) {
                Text(actionLabel, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SendSosTestCard(
    connectedCount: Int,
    onSend: (EmergencyType, String) -> Unit
) {
    var selectedType by remember { mutableStateOf(EmergencyType.SOS) }
    var customText by remember { mutableStateOf("Test emergency beacon from ResQMesh node") }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Dispatch Emergency Broadcast",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(EmergencyType.SOS, EmergencyType.MEDICAL, EmergencyType.FIRE).forEach { type ->
                    val isSelected = selectedType == type
                    Button(
                        onClick = { selectedType = type },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isSelected) Color(0xFFD32F2F) else Color.LightGray
                        )
                    ) {
                        Text(type.name, fontSize = 11.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = { onSend(selectedType, customText) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "🚨 Broadcast ${selectedType.name} (Peers: $connectedCount)",
                    fontWeight = FontWeight.Bold
                )
            }

            if (connectedCount == 0) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Note: No peers connected. Alert will be persisted in Room as PENDING_SEND and flushed when a peer connects.",
                    fontSize = 11.sp,
                    color = Color.Gray
                )
            }
        }
    }
}

@Composable
private fun MessageRecordCard(record: MessageRecord) {
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val formattedTime = remember(record.message.timestamp) {
        formatter.format(Date(record.message.timestamp))
    }

    val isLocal = record.origin == MessageOrigin.CREATED_LOCALLY

    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isLocal) Color(0xFFE3F2FD) else Color(0xFFFFF8E1)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .background(
                                color = when (record.message.emergencyType) {
                                    EmergencyType.SOS -> Color(0xFFD32F2F)
                                    EmergencyType.MEDICAL -> Color(0xFF1976D2)
                                    EmergencyType.FIRE -> Color(0xFFE65100)
                                    else -> Color(0xFF5D4037)
                                },
                                shape = RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = record.message.emergencyType.name,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isLocal) "LOCAL" else "RELAYED",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.DarkGray
                    )
                }

                StatusBadge(status = record.deliveryStatus)
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = record.message.message ?: "Emergency alert beacon",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )

            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "ID: ${record.message.messageId.take(8)}... | Sender: ${record.message.senderId.take(10)}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color.Gray
                )
                Text(
                    text = "Hops: ${record.message.hopCount}/${record.message.maxHops} | $formattedTime",
                    fontSize = 10.sp,
                    color = Color.Gray
                )
            }
        }
    }
}

@Composable
private fun StatusBadge(status: DeliveryStatus) {
    val (bgColor, textColor) = when (status) {
        DeliveryStatus.SENT, DeliveryStatus.TRANSFERRED_TO_PEER, DeliveryStatus.FORWARDED -> Color(0xFF2E7D32) to Color.White
        DeliveryStatus.ACK_RECEIVED -> Color(0xFF1B5E20) to Color.White
        DeliveryStatus.PENDING_SEND, DeliveryStatus.PENDING_FORWARD, DeliveryStatus.SENDING -> Color(0xFF1565C0) to Color.White
        DeliveryStatus.RETRY_PENDING -> Color(0xFFE65100) to Color.White
        DeliveryStatus.EXPIRED -> Color(0xFF616161) to Color.White
        DeliveryStatus.FAILED -> Color(0xFFC62828) to Color.White
        DeliveryStatus.IDLE -> Color(0xFF757575) to Color.White
    }

    Box(
        modifier = Modifier
            .background(bgColor, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = status.name,
            color = textColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun EmptyListCard(text: String) {
    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(14.dp),
            fontSize = 12.sp,
            color = Color.Gray
        )
    }
}

@Composable
private fun GatewayControlCard(
    gatewayManager: GatewayUploadManager,
    onToggleRole: () -> Unit,
    onSyncNow: () -> Unit
) {
    val role by gatewayManager.roleRepository.observeRole().collectAsState()
    val isOnline by gatewayManager.connectivityObserver.observeNetworkState().collectAsState(
        initial = gatewayManager.connectivityObserver.isOnline()
    )
    val outboxItems by gatewayManager.outboxRepository.observeOutbox().collectAsState(initial = emptyList())
    val lastError by gatewayManager.lastUploadError.collectAsState()
    val isUploading by gatewayManager.isUploading.collectAsState()

    val pendingCount = remember(outboxItems) {
        outboxItems.count {
            it.uploadStatus == com.resqmesh.app.gateway.model.GatewayUploadStatus.PENDING_UPLOAD ||
                    it.uploadStatus == com.resqmesh.app.gateway.model.GatewayUploadStatus.RETRY_PENDING
        }
    }
    val uploadedCount = remember(outboxItems) {
        outboxItems.count {
            it.uploadStatus == com.resqmesh.app.gateway.model.GatewayUploadStatus.UPLOADED
        }
    }
    val isGatewayActive = role == GatewayRole.GATEWAY_NODE

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isGatewayActive) Color(0xFFEDE7F6) else MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Gateway Uplink (Supabase)",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = if (isGatewayActive) "Role: GATEWAY NODE (Active)" else "Role: NORMAL MESH NODE",
                        fontSize = 12.sp,
                        color = if (isGatewayActive) Color(0xFF512DA8) else Color.Gray,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Button(
                    onClick = onToggleRole,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isGatewayActive) Color(0xFF512DA8) else Color(0xFF455A64)
                    )
                ) {
                    Text(
                        text = if (isGatewayActive) "Disable Gateway" else "Enable Gateway",
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Connectivity & Backend status indicators
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(isOk = isOnline)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isOnline) "Internet: Connected" else "Internet: Offline (Outbox Queued)",
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(isOk = gatewayManager.config.isConfigured)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (gatewayManager.config.isConfigured) "Backend: Configured" else "Backend: Missing credentials (local.properties)",
                    fontSize = 12.sp
                )
            }

            if (isGatewayActive) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Outbox: $pendingCount Pending | $uploadedCount Uploaded",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )

                    Button(
                        onClick = onSyncNow,
                        enabled = isOnline && pendingCount > 0 && !isUploading,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF512DA8))
                    ) {
                        Text(
                            text = if (isUploading) "Uploading..." else "Upload Now",
                            fontSize = 11.sp
                        )
                    }
                }

                if (lastError != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Last error: $lastError",
                        color = Color(0xFFC62828),
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
