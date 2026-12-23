package com.resqmesh.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.resqmesh.app.domain.model.MessageRecord
import com.resqmesh.app.gateway.model.GatewayRole
import com.resqmesh.app.gateway.service.GatewayUploadManager
import com.resqmesh.app.network.MeshMessageRelay
import com.resqmesh.app.network.NearbyConnectionState
import com.resqmesh.app.network.NearbyMeshTransport
import com.resqmesh.app.ui.components.EmptyStateCard
import com.resqmesh.app.ui.components.IconAlerts
import com.resqmesh.app.ui.components.IconGateway
import com.resqmesh.app.ui.components.IconMesh
import com.resqmesh.app.ui.components.PriorityBadge
import com.resqmesh.app.ui.components.SectionHeader
import com.resqmesh.app.ui.components.StatusBadge
import com.resqmesh.app.ui.theme.EmergencyRed
import com.resqmesh.app.ui.theme.EmergencyRedContainer
import com.resqmesh.app.ui.theme.EmergencyRedGlow
import com.resqmesh.app.ui.theme.EmergencyRedHover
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    relay: MeshMessageRelay,
    gatewayManager: GatewayUploadManager?,
    onNavigateToCreateSos: () -> Unit,
    onNavigateToNearby: () -> Unit,
    onNavigateToAlerts: () -> Unit,
    onNavigateToGateway: () -> Unit,
    onNavigateToAlertDetail: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val transport = relay.transport as? NearbyMeshTransport
    val connectionState by transport?.connectionState?.collectAsState()
        ?: remember { mutableStateOf(NearbyConnectionState()) }

    val allRecords by relay.repository.observeRecords().collectAsState(initial = emptyList())
    val recentRecords = remember(allRecords) { allRecords.take(3) }

    val isOnline = gatewayManager?.connectivityObserver?.isOnline() ?: false

    val roleState = gatewayManager?.roleRepository?.observeRole()?.collectAsState(initial = GatewayRole.NORMAL_NODE)
    val role = roleState?.value ?: GatewayRole.NORMAL_NODE

    val outboxState = gatewayManager?.outboxRepository?.observeOutbox()?.collectAsState(initial = emptyList())
    val outboxItems = outboxState?.value ?: emptyList()

    val pendingCount = remember(outboxItems) {
        outboxItems.count {
            it.uploadStatus == com.resqmesh.app.gateway.model.GatewayUploadStatus.PENDING_UPLOAD ||
                    it.uploadStatus == com.resqmesh.app.gateway.model.GatewayUploadStatus.RETRY_PENDING
        }
    }
    val isGatewayEnabled = role == GatewayRole.GATEWAY_NODE

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ResQDarkBg)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp)
    ) {
        // 1. Critical SOS Primary Action Hero
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = androidx.compose.ui.graphics.SolidColor(EmergencyRed.copy(alpha = 0.5f))
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "EMERGENCY BROADCAST",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp,
                            color = EmergencyRedGlow
                        )

                        Box(
                            modifier = Modifier
                                .background(EmergencyRedContainer, RoundedCornerShape(12.dp))
                                .border(1.dp, EmergencyRed, RoundedCornerShape(12.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "OFFLINE READY",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Prominent Tactile SOS Action Button
                    Button(
                        onClick = onNavigateToCreateSos,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmergencyRed,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .border(2.dp, EmergencyRedGlow, RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .background(Color.White, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "BROADCAST SOS ALERT",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "Broadcasts critical distress beacon immediately across nearby peer devices without cellular network or internet connection.",
                        fontSize = 11.sp,
                        color = TextSecondary,
                        lineHeight = 15.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }

        // 2. Live Mesh Network Status Card
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigateToNearby() }
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconMesh(tint = InfoBlue, size = 18.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "NEARBY MESH NETWORK",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp,
                                color = TextPrimary
                            )
                        }

                        Text(
                            text = "Manage →",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = InfoBlue
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Connected Peers Metric
                        NetworkMetricTile(
                            label = "CONNECTED PEERS",
                            value = "${connectionState.connectedEndpoints.size}",
                            statusColor = if (connectionState.hasConnectedPeers) SuccessGreen else WarningAmber,
                            modifier = Modifier.weight(1f)
                        )

                        // Advertising Metric
                        NetworkMetricTile(
                            label = "ADVERTISING",
                            value = if (connectionState.isAdvertising) "ACTIVE" else "IDLE",
                            statusColor = if (connectionState.isAdvertising) SuccessGreen else TextMuted,
                            modifier = Modifier.weight(1f)
                        )

                        // Discovery Metric
                        NetworkMetricTile(
                            label = "DISCOVERY",
                            value = if (connectionState.isDiscovering) "SCANNING" else "IDLE",
                            statusColor = if (connectionState.isDiscovering) InfoBlue else TextMuted,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 3. Gateway Uplink Telemetry Card (when available)
        if (gatewayManager != null) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ResQSurface),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigateToGateway() }
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconGateway(tint = if (isGatewayEnabled) SuccessGreen else TextMuted, size = 18.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "GATEWAY CLOUD UPLINK",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp,
                                    color = TextPrimary
                                )
                            }

                            Text(
                                text = "Details →",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = InfoBlue
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = if (isGatewayEnabled) "Role: GATEWAY (Syncing to Supabase)" else "Role: Standard Mesh Node",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isGatewayEnabled) SuccessGreen else TextSecondary
                                )
                                Text(
                                    text = if (isOnline) "Internet: Connected" else "Internet: Offline (Outbox Queued)",
                                    fontSize = 11.sp,
                                    color = if (isOnline) SuccessGreen else WarningAmber
                                )
                            }

                            if (isGatewayEnabled) {
                                Box(
                                    modifier = Modifier
                                        .background(ResQSurfaceElevated, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "$pendingCount PENDING",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (pendingCount > 0) WarningAmber else SuccessGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Recent Received Emergency Alerts Section
        item {
            SectionHeader(
                title = "RECENT EMERGENCY ALERTS (${allRecords.size})",
                statusColor = if (allRecords.isNotEmpty()) EmergencyRed else TextMuted,
                actionText = if (allRecords.size > 3) "View All (${allRecords.size})" else null,
                onAction = onNavigateToAlerts
            )
        }

        if (recentRecords.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "Emergency Network Ready",
                    description = "No active SOS alerts received or stored yet. Any emergency beacons received over mesh will be recorded here immediately."
                )
            }
        } else {
            items(recentRecords, key = { it.message.messageId }) { record ->
                HomeAlertCard(
                    record = record,
                    onClick = { onNavigateToAlertDetail(record.message.messageId) }
                )
            }
        }
    }
}

@Composable
private fun NetworkMetricTile(
    label: String,
    value: String,
    statusColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(ResQSurfaceElevated, RoundedCornerShape(8.dp))
            .border(1.dp, ResQSurfaceBorder, RoundedCornerShape(8.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = value,
                fontSize = 14.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = statusColor
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = TextMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HomeAlertCard(
    record: MessageRecord,
    onClick: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val formattedTime = remember(record.message.timestamp) {
        formatter.format(Date(record.message.timestamp))
    }

    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = ResQSurface),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PriorityBadge(priority = record.message.priority)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = record.message.emergencyType.name.replace('_', ' '),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }

                StatusBadge(status = record.deliveryStatus)
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = record.message.message ?: "Emergency alert beacon broadcast from node",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = TextSecondary,
                maxLines = 2
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Origin: ${record.origin.name.take(12)}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TextMuted
                )
                Text(
                    text = "Hops: ${record.message.hopCount}/${record.message.maxHops} • $formattedTime",
                    fontSize = 10.sp,
                    color = TextMuted
                )
            }
        }
    }
}
