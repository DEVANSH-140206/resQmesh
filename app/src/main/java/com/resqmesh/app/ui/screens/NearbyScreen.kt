package com.resqmesh.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.resqmesh.app.network.NearbyConnectionState
import com.resqmesh.app.network.NearbyEndpoint
import com.resqmesh.app.network.NearbyMeshTransport
import com.resqmesh.app.network.NearbyPermissionManager
import com.resqmesh.app.network.NearbyRadioManager
import com.resqmesh.app.ui.components.EmptyStateCard
import com.resqmesh.app.ui.components.IconMesh
import com.resqmesh.app.ui.components.SectionHeader
import com.resqmesh.app.ui.theme.EmergencyRed
import com.resqmesh.app.ui.theme.EmergencyRedContainer
import com.resqmesh.app.ui.theme.InfoBlue
import com.resqmesh.app.ui.theme.ResQDarkBg
import com.resqmesh.app.ui.theme.ResQSurface
import com.resqmesh.app.ui.theme.ResQSurfaceBorder
import com.resqmesh.app.ui.theme.ResQSurfaceElevated
import com.resqmesh.app.ui.theme.SuccessGreen
import com.resqmesh.app.ui.theme.TextMuted
import com.resqmesh.app.ui.theme.TextPrimary
import com.resqmesh.app.ui.theme.TextSecondary
import com.resqmesh.app.ui.theme.WarningAmber
import kotlinx.coroutines.launch

@Composable
fun NearbyScreen(
    transport: NearbyMeshTransport?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val connectionState by transport?.connectionState?.collectAsState()
        ?: remember { mutableStateOf(NearbyConnectionState()) }

    var permissionsGranted by remember { mutableStateOf(NearbyPermissionManager.hasAllPermissions(context)) }
    var radioStatus by remember { mutableStateOf(NearbyRadioManager.checkRadioStatus(context)) }
    var pendingActionAfterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showSettingsRationaleDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        permissionsGranted = results.values.all { it }
        radioStatus = NearbyRadioManager.checkRadioStatus(context)
        if (permissionsGranted) {
            pendingActionAfterPermission?.invoke()
            pendingActionAfterPermission = null
        } else {
            val activity = context as? android.app.Activity
            val permanentlyDenied = activity != null && results.keys.any {
                NearbyPermissionManager.isPermanentlyDenied(activity, it)
            }
            if (permanentlyDenied) {
                showSettingsRationaleDialog = true
            }
            pendingActionAfterPermission = null
        }
    }

    val requestPermissionsAndExecute: (() -> Unit) -> Unit = { action ->
        val missing = NearbyPermissionManager.getMissingPermissions(context)
        if (missing.isEmpty()) {
            permissionsGranted = true
            action()
        } else {
            pendingActionAfterPermission = action
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    LaunchedEffect(Unit) {
        permissionsGranted = NearbyPermissionManager.hasAllPermissions(context)
        radioStatus = NearbyRadioManager.checkRadioStatus(context)
    }

    if (showSettingsRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsRationaleDialog = false },
            title = {
                Text(
                    text = "Permissions Required",
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Text(
                    text = "Nearby device and Bluetooth permissions are required to discover and connect with local emergency mesh peers. Please enable them in app settings.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSettingsRationaleDialog = false
                        context.startActivity(NearbyRadioManager.createAppSettingsIntent(context.packageName))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = InfoBlue)
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showSettingsRationaleDialog = false }) {
                    Text("Cancel", color = TextMuted)
                }
            },
            containerColor = ResQSurface,
            shape = RoundedCornerShape(12.dp)
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ResQDarkBg)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp)
    ) {
        // 1. Hardware & Radio Readiness Card
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = androidx.compose.ui.graphics.SolidColor(
                        if (permissionsGranted && radioStatus.isReady) SuccessGreen.copy(alpha = 0.5f) else WarningAmber.copy(alpha = 0.5f)
                    )
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "RADIO & PERMISSION READINESS",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp,
                            color = if (permissionsGranted && radioStatus.isReady) SuccessGreen else WarningAmber
                        )

                        Text(
                            text = if (permissionsGranted && radioStatus.isReady) "READY FOR P2P" else "ACTION REQUIRED",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (permissionsGranted && radioStatus.isReady) SuccessGreen else WarningAmber
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    RadioCheckItem(label = "Nearby Permissions", isOk = permissionsGranted)
                    RadioCheckItem(label = "Bluetooth Hardware", isOk = radioStatus.isBluetoothEnabled)
                    RadioCheckItem(
                        label = "Wi-Fi Hardware",
                        isOk = radioStatus.isWifiEnabled,
                        statusOverride = if (!radioStatus.isWifiAvailable) "Unavailable / Unknown" else null
                    )
                    RadioCheckItem(label = "Location Services", isOk = radioStatus.isLocationEnabled)

                    if (radioStatus.blockers.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        radioStatus.blockers.forEach { blocker ->
                            Text(
                                text = "• $blocker",
                                fontSize = 11.sp,
                                color = WarningAmber,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!permissionsGranted) {
                            Button(
                                onClick = {
                                    requestPermissionsAndExecute {}
                                },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = InfoBlue)
                            ) {
                                Text("Grant Permissions", fontSize = 11.sp)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                radioStatus = NearbyRadioManager.checkRadioStatus(context)
                                permissionsGranted = NearbyPermissionManager.hasAllPermissions(context)
                            },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Refresh Status", fontSize = 11.sp, color = TextPrimary)
                        }
                    }
                }
            }
        }

        // 2. Transport Advertising & Discovery Controls Card
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "MESH TRANSPORT CONTROLS",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.5.sp,
                        color = TextPrimary
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Advertising Control
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(text = "Nearby Advertising", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                            Text(
                                text = if (connectionState.isAdvertising) "Broadcasting presence to mesh peers" else "Advertising is idle",
                                fontSize = 11.sp,
                                color = if (connectionState.isAdvertising) SuccessGreen else TextMuted
                            )
                        }

                        if (connectionState.isAdvertising) {
                            Button(
                                onClick = { transport?.connectionManager?.stopAdvertising() },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmergencyRed)
                            ) {
                                Text("Stop", fontSize = 11.sp)
                            }
                        } else {
                            Button(
                                onClick = {
                                    requestPermissionsAndExecute {
                                        scope.launch { transport?.connectionManager?.startAdvertising() }
                                    }
                                },
                                enabled = radioStatus.isReady,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen)
                            ) {
                                Text("Advertise", fontSize = 11.sp)
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = ResQSurfaceBorder)

                    // Discovery Control
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(text = "Peer Discovery", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                            Text(
                                text = if (connectionState.isDiscovering) "Scanning local frequencies for peers..." else "Discovery is idle",
                                fontSize = 11.sp,
                                color = if (connectionState.isDiscovering) InfoBlue else TextMuted
                            )
                        }

                        if (connectionState.isDiscovering) {
                            Button(
                                onClick = { transport?.connectionManager?.stopDiscovery() },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmergencyRed)
                            ) {
                                Text("Stop", fontSize = 11.sp)
                            }
                        } else {
                            Button(
                                onClick = {
                                    requestPermissionsAndExecute {
                                        scope.launch { transport?.connectionManager?.startDiscovery() }
                                    }
                                },
                                enabled = radioStatus.isReady,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = InfoBlue)
                            ) {
                                Text("Discover", fontSize = 11.sp)
                            }
                        }
                    }

                    if (connectionState.isAdvertising || connectionState.isDiscovering || connectionState.hasConnectedPeers) {
                        Spacer(modifier = Modifier.height(14.dp))
                        OutlinedButton(
                            onClick = { transport?.connectionManager?.stopAll() },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Stop All Sessions & Disconnect", fontSize = 11.sp, color = EmergencyRed)
                        }
                    }

                    if (connectionState.lastErrorMessage != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Transport Notice: ${connectionState.lastErrorMessage}",
                            color = WarningAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        // 3. Connected Mesh Peers Section
        item {
            SectionHeader(
                title = "CONNECTED MESH PEERS (${connectionState.connectedEndpoints.size})",
                statusColor = if (connectionState.hasConnectedPeers) SuccessGreen else TextMuted
            )
        }

        if (connectionState.connectedEndpoints.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "No Connected Peers",
                    description = "When another ResQMesh device is in range, active advertising and discovery will establish an encrypted P2P cluster link automatically."
                )
            }
        } else {
            items(connectionState.connectedEndpoints.values.toList(), key = { it.id }) { peer ->
                PeerCard(
                    peer = peer,
                    isConnected = true,
                    onAction = { transport?.connectionManager?.disconnectFromEndpoint(peer.id) },
                    actionLabel = "Disconnect"
                )
            }
        }

        // 4. Discovered Nearby Devices Section
        item {
            SectionHeader(
                title = "DISCOVERED NEARBY DEVICES (${connectionState.discoveredEndpoints.size})",
                statusColor = if (connectionState.discoveredEndpoints.isNotEmpty()) InfoBlue else TextMuted
            )
        }

        if (connectionState.discoveredEndpoints.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "No Discovered Devices",
                    description = "No external mesh beacons detected nearby. Ensure discovery is scanning and nearby peers are advertising."
                )
            }
        } else {
            items(connectionState.discoveredEndpoints.values.toList(), key = { it.id }) { peer ->
                PeerCard(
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
    }
}

@Composable
private fun RadioCheckItem(
    label: String,
    isOk: Boolean,
    statusOverride: String? = null
) {
    val displayStatus = statusOverride ?: if (isOk) "Granted / Enabled" else "Disabled / Missing"
    val dotColor = when {
        statusOverride != null -> WarningAmber
        isOk -> SuccessGreen
        else -> WarningAmber
    }
    val textColor = when {
        statusOverride != null -> TextMuted
        isOk -> TextPrimary
        else -> WarningAmber
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(dotColor, CircleShape)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "$label: $displayStatus",
            fontSize = 11.sp,
            color = textColor
        )
    }
}

@Composable
private fun PeerCard(
    peer: NearbyEndpoint,
    isConnected: Boolean,
    onAction: () -> Unit,
    actionLabel: String
) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = ResQSurface),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = androidx.compose.ui.graphics.SolidColor(
                if (isConnected) SuccessGreen.copy(alpha = 0.5f) else ResQSurfaceBorder
            )
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .padding(14.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(if (isConnected) SuccessGreen else InfoBlue, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = peer.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = TextPrimary
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = "Endpoint ID: ${peer.id}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TextMuted
                )

                if (peer.authenticationDigits != null) {
                    Text(
                        text = "Auth Token: ${peer.authenticationDigits}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = InfoBlue
                    )
                }
            }

            Button(
                onClick = onAction,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isConnected) EmergencyRed else InfoBlue
                )
            ) {
                Text(actionLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
