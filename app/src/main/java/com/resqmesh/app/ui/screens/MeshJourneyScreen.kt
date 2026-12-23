package com.resqmesh.app.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.resqmesh.app.data.local.hop.HopEventType
import com.resqmesh.app.data.local.hop.MessageHopRepository
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.MessageRecord
import com.resqmesh.app.domain.repository.EmergencyMessageRepository
import com.resqmesh.app.gateway.model.GatewayUploadStatus
import com.resqmesh.app.gateway.service.GatewayUploadManager
import com.resqmesh.app.ui.components.DarkTacticalMapBackdrop
import com.resqmesh.app.ui.theme.CoalBorder
import com.resqmesh.app.ui.theme.CoalDark
import com.resqmesh.app.ui.theme.CoalElevated
import com.resqmesh.app.ui.theme.CrimsonBorder
import com.resqmesh.app.ui.theme.CrimsonBright
import com.resqmesh.app.ui.theme.CrimsonDark
import com.resqmesh.app.ui.theme.CrimsonPrimary
import com.resqmesh.app.ui.theme.SuccessGreen
import com.resqmesh.app.ui.theme.TextMuted
import com.resqmesh.app.ui.theme.TextPrimary
import com.resqmesh.app.ui.theme.TextSecondary
import com.resqmesh.app.ui.theme.WarningAmber
import com.resqmesh.app.ui.util.DeviceLocationHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Screen 3 — Mesh Journey (Crimson & Coal Style 1 Reference).
 *
 * - Dark street map backdrop with crimson accents & attribution.
 * - Top floating card: circular red person icon + MESH JOURNEY + "Original Offline Message Flow".
 * - Visualizes ONLY real recorded hops for the selected SOS message:
 *   - Original sender (YOU or remote senderId).
 *   - Real confirmed relay phones / hop transitions (3D cube node badges + red directional arrows).
 *   - Internet Gateway card showing actual upload status ([DELIVERED], [PENDING], [OFFLINE], etc.).
 * - Never draws simulated arrows or fake hops. If no hops have occurred yet, honestly shows
 *   waiting/queued state without fabricated intermediate devices.
 */
@Composable
fun MeshJourneyScreen(
    selectedMessageId: String?,
    repository: EmergencyMessageRepository,
    hopRepository: MessageHopRepository?,
    gatewayManager: GatewayUploadManager?,
    onSelectMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val allRecords by repository.observeRecords().collectAsState(initial = emptyList())
    val activeRecord: MessageRecord? = remember(allRecords, selectedMessageId) {
        if (selectedMessageId != null) {
            allRecords.firstOrNull { it.message.messageId == selectedMessageId } ?: allRecords.firstOrNull()
        } else {
            allRecords.firstOrNull()
        }
    }

    val hopsFlow = remember(activeRecord?.message?.messageId, hopRepository) {
        val msgId = activeRecord?.message?.messageId
        if (msgId != null && hopRepository != null) {
            hopRepository.observeHopsForMessage(msgId)
        } else {
            kotlinx.coroutines.flow.flowOf(emptyList())
        }
    }
    val realHops by hopsFlow.collectAsState(initial = emptyList())

    val outboxFlow = remember(gatewayManager) {
        gatewayManager?.outboxRepository?.observeOutbox() ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }
    val outboxItems by outboxFlow.collectAsState(initial = emptyList())
    val outboxItem = remember(outboxItems, activeRecord?.message?.messageId) {
        val msgId = activeRecord?.message?.messageId
        if (msgId != null) outboxItems.firstOrNull { it.messageId == msgId } else null
    }
    val isOnline = gatewayManager?.connectivityObserver?.isOnline() ?: false

    val scope = rememberCoroutineScope()
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var messageToDelete by remember { mutableStateOf<String?>(null) }

    var messagePickerExpanded by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Dark Map Backdrop
        DarkTacticalMapBackdrop(
            attributionText = if (activeRecord?.message?.hasLocation == true) {
                "Schematic Flow • GPS Tagged (${DeviceLocationHelper.formatCoordinates(activeRecord.message.coordinates)})"
            } else {
                "Honest Schematic Node Connection • Location Unavailable"
            }
        )

        // 2. Main Scrollable Journey Content
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // --- Top Floating Header Card (Match Reference) ---
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(12.dp, RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .background(CoalDark.copy(alpha = 0.94f))
                        .border(1.dp, CoalBorder, RoundedCornerShape(16.dp))
                        .clickable(enabled = allRecords.size > 1) { messagePickerExpanded = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    // Circular red person icon matching reference
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF3A0E0C))
                            .border(1.5.dp, CrimsonPrimary, CircleShape)
                    ) {
                        Canvas(modifier = Modifier.size(20.dp)) {
                            drawCircle(
                                color = Color(0xFFFF5A36),
                                radius = size.width * 0.22f,
                                center = Offset(size.width * 0.5f, size.height * 0.34f)
                            )
                            val shoulders = Path().apply {
                                moveTo(size.width * 0.2f, size.height * 0.85f)
                                quadraticTo(size.width * 0.5f, size.height * 0.56f, size.width * 0.8f, size.height * 0.85f)
                            }
                            drawPath(shoulders, color = Color(0xFFFF5A36))
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "MESH JOURNEY",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp,
                            color = TextPrimary
                        )
                        Text(
                            text = if (activeRecord != null) {
                                "${activeRecord.message.emergencyType.name.replace('_', ' ')} • Original Offline Message Flow"
                            } else {
                                "Original Offline Message Flow"
                            },
                            fontSize = 11.sp,
                            color = TextSecondary,
                            maxLines = 1
                        )
                    }

                    if (allRecords.size > 1) {
                        Text(
                            text = "▼",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }

                DropdownMenu(
                    expanded = messagePickerExpanded,
                    onDismissRequest = { messagePickerExpanded = false },
                    modifier = Modifier
                        .background(CoalElevated)
                        .border(1.dp, CoalBorder, RoundedCornerShape(8.dp))
                ) {
                    val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
                    allRecords.take(10).forEach { rec ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${rec.message.emergencyType.name} • ${fmt.format(Date(rec.message.timestamp))} (${rec.deliveryStatus.name})",
                                    fontSize = 12.sp,
                                    color = if (rec.message.messageId == activeRecord?.message?.messageId) CrimsonBright else TextPrimary
                                )
                            },
                            onClick = {
                                messagePickerExpanded = false
                                onSelectMessage(rec.message.messageId)
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (activeRecord == null) {
                // Honest empty state when no SOS has been authored or received yet
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CoalDark.copy(alpha = 0.9f))
                        .border(1.dp, CoalBorder, RoundedCornerShape(14.dp))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "NO ACTIVE SOS JOURNEY",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Send an SOS or receive a peer distress alert to inspect its verified hop-by-hop offline propagation.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                // --- Real Message Telemetry Summary Strip ---
                MessageStatusBanner(record = activeRecord)

                Spacer(modifier = Modifier.height(22.dp))

                // --- Real Sender Node ---
                val originLabel = if (activeRecord.origin == MessageOrigin.CREATED_LOCALLY) {
                    "YOU (${activeRecord.message.senderId})"
                } else {
                    activeRecord.message.senderId
                }
                val locationSubtitle = if (activeRecord.message.hasLocation) {
                    DeviceLocationHelper.formatCoordinates(activeRecord.message.coordinates)
                } else {
                    "LOCATION UNAVAILABLE"
                }

                SenderOriginNode(
                    label = originLabel,
                    subtitle = locationSubtitle
                )

                // --- Real Recorded Hops ONLY (never simulated) ---
                val confirmedRelayHops = remember(realHops) {
                    realHops.filter {
                        it.eventType == HopEventType.SENT_TO_PEER ||
                            it.eventType == HopEventType.RECEIVED_FROM_PEER ||
                            it.eventType == HopEventType.FORWARDED_TO_PEER
                    }
                }

                if (confirmedRelayHops.isEmpty()) {
                    // Honest representation when no peer transfer has been confirmed yet
                    if (activeRecord.message.hopCount > 0) {
                        // Incoming message arrived with existing hop count before local tracking
                        DiagonalCrimsonArrow(pointingRight = true)
                        RelayCubeNode(
                            deviceLabel = "Upstream Relay (${activeRecord.message.hopCount} hop${if (activeRecord.message.hopCount == 1) "" else "s"})",
                            hopTimestamp = activeRecord.message.timestamp,
                            alignRight = true
                        )
                    } else {
                        Spacer(modifier = Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(CoalDark.copy(alpha = 0.9f))
                                .border(1.dp, CoalBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            val waitingText = when (activeRecord.deliveryStatus) {
                                DeliveryStatus.PENDING_SEND,
                                DeliveryStatus.RETRY_PENDING -> "Waiting for nearby peer to confirm transfer..."
                                DeliveryStatus.SENT -> "Transmitting to peer (awaiting physical confirmation)..."
                                DeliveryStatus.FAILED -> "Transmission failed — waiting for retry"
                                DeliveryStatus.EXPIRED -> "Alert TTL expired"
                                else -> "Stored locally • Ready for peer relay"
                            }
                            Text(
                                text = waitingText,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = WarningAmber
                            )
                        }
                    }
                } else {
                    confirmedRelayHops.forEachIndexed { index, hop ->
                        val alignRight = index % 2 == 0
                        DiagonalCrimsonArrow(pointingRight = alignRight)
                        RelayCubeNode(
                            deviceLabel = when (hop.eventType) {
                                HopEventType.RECEIVED_FROM_PEER -> "${hop.senderDevice} → ${hop.receivingDevice}"
                                else -> hop.receivingDevice
                            },
                            hopTimestamp = hop.timestamp,
                            hopNumber = hop.hopNumber,
                            alignRight = alignRight
                        )
                    }
                }

                // Arrow into Gateway only if uploaded OR confirmed transfer to gateway
                val isGatewayDelivered = outboxItem?.uploadStatus == GatewayUploadStatus.UPLOADED
                if (isGatewayDelivered) {
                    DiagonalCrimsonArrow(pointingRight = confirmedRelayHops.size % 2 == 0)
                } else {
                    Spacer(modifier = Modifier.height(22.dp))
                }

                // --- Internet Gateway Card (Match Reference Bottom Card) ---
                InternetGatewayStatusCard(
                    uploadStatus = outboxItem?.uploadStatus,
                    isOnline = isOnline
                )

                // --- Journey History Section ---
                val historyRecords = remember(allRecords, activeRecord) {
                    allRecords.filter { it.message.messageId != activeRecord.message.messageId }
                }

                if (historyRecords.isNotEmpty() || allRecords.size > 1) {
                    Spacer(modifier = Modifier.height(28.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "JOURNEY HISTORY (${historyRecords.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp,
                            color = TextSecondary
                        )

                        Text(
                            text = "CLEAR COMPLETED",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = CrimsonBright,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(CoalDark)
                                .border(1.dp, CrimsonBorder.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                .clickable { showClearHistoryDialog = true }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
                    historyRecords.forEach { rec ->
                        val canDelete = rec.deliveryStatus.isTerminal

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CoalDark.copy(alpha = 0.85f))
                                .border(1.dp, CoalBorder, RoundedCornerShape(10.dp))
                                .clickable { onSelectMessage(rec.message.messageId) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${rec.message.emergencyType.name} • ${fmt.format(Date(rec.message.timestamp))}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Status: ${rec.deliveryStatus.name} • Hops: ${rec.message.hopCount}",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (rec.deliveryStatus == DeliveryStatus.ACK_RECEIVED) SuccessGreen else TextMuted
                                )
                            }

                            if (canDelete) {
                                Text(
                                    text = "✕",
                                    fontSize = 13.sp,
                                    color = TextMuted,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { messageToDelete = rec.message.messageId }
                                        .padding(6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Confirmation Dialog for Clearing Completed History
        if (showClearHistoryDialog) {
            AlertDialog(
                onDismissRequest = { showClearHistoryDialog = false },
                title = { Text("Clear Completed History?", fontWeight = FontWeight.Bold, color = TextPrimary) },
                text = {
                    Text(
                        "This will remove delivered and completed journey logs from your local database. Active and pending emergency SOS records will never be deleted.",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showClearHistoryDialog = false
                            scope.launch {
                                repository.clearCompletedHistory()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                    ) {
                        Text("Clear Completed")
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { showClearHistoryDialog = false }) {
                        Text("Cancel", color = TextMuted)
                    }
                },
                containerColor = CoalDark,
                shape = RoundedCornerShape(14.dp)
            )
        }

        // Confirmation Dialog for Individual Message Deletion
        messageToDelete?.let { msgId ->
            AlertDialog(
                onDismissRequest = { messageToDelete = null },
                title = { Text("Delete Journey Record?", fontWeight = FontWeight.Bold, color = TextPrimary) },
                text = {
                    Text(
                        "Are you sure you want to remove this completed journey from history?",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            messageToDelete = null
                            scope.launch {
                                repository.deleteCompletedMessage(msgId)
                                hopRepository?.deleteHopsForMessage(msgId)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                    ) {
                        Text("Delete")
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { messageToDelete = null }) {
                        Text("Cancel", color = TextMuted)
                    }
                },
                containerColor = CoalDark,
                shape = RoundedCornerShape(14.dp)
            )
        }
    }
}

@Composable
private fun MessageStatusBanner(record: MessageRecord) {
    val statusText = when (record.deliveryStatus) {
        DeliveryStatus.PENDING_SEND, DeliveryStatus.RETRY_PENDING -> "QUEUED FOR MESH PEER"
        DeliveryStatus.SENDING, DeliveryStatus.SENT -> "SENDING TO PEER"
        DeliveryStatus.TRANSFERRED_TO_PEER -> "TRANSFERRED TO PEER"
        DeliveryStatus.PENDING_FORWARD -> "QUEUED FOR RELAY"
        DeliveryStatus.FORWARDED -> "FORWARDED ACROSS MESH"
        DeliveryStatus.ACK_RECEIVED -> if (record.message.hopCount <= 1) "DELIVERED — BLUETOOTH — HOP #1" else "DELIVERED — BLUETOOTH — HOP #${record.message.hopCount}"
        DeliveryStatus.FAILED -> "DELIVERY FAILED"
        DeliveryStatus.EXPIRED -> "EXPIRED"
        DeliveryStatus.IDLE -> "RECEIVED"
    }

    val statusColor = when (record.deliveryStatus) {
        DeliveryStatus.TRANSFERRED_TO_PEER,
        DeliveryStatus.FORWARDED,
        DeliveryStatus.ACK_RECEIVED -> SuccessGreen
        DeliveryStatus.FAILED, DeliveryStatus.EXPIRED -> CrimsonBright
        else -> WarningAmber
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CoalDark.copy(alpha = 0.9f))
            .border(1.dp, CoalBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = "STATUS: $statusText",
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = statusColor
            )
            if (!record.message.message.isNullOrBlank()) {
                Text(
                    text = record.message.message,
                    fontSize = 11.sp,
                    color = TextSecondary,
                    maxLines = 1
                )
            }
        }
        Text(
            text = "HOPS ${record.message.hopCount}/${record.message.maxHops}",
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = TextMuted
        )
    }
}

@Composable
private fun SenderOriginNode(
    label: String,
    subtitle: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .shadow(10.dp, CircleShape, spotColor = CrimsonBright)
                    .clip(CircleShape)
                    .background(CrimsonBright)
                    .border(2.dp, Color(0xFFFFB0B3), CircleShape)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun RelayCubeNode(
    deviceLabel: String,
    hopTimestamp: Long,
    hopNumber: Int? = null,
    alignRight: Boolean
) {
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalArrangement = if (alignRight) Arrangement.End else Arrangement.Start
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // 3D Isometric Hexagonal Cube Icon matching Reference
            Canvas(modifier = Modifier.size(56.dp)) {
                val w = size.width
                val h = size.height
                val cx = w * 0.5f
                val cy = h * 0.5f
                val r = w * 0.42f

                val hex = Path().apply {
                    moveTo(cx, cy - r)
                    lineTo(cx + r * 0.866f, cy - r * 0.5f)
                    lineTo(cx + r * 0.866f, cy + r * 0.5f)
                    lineTo(cx, cy + r)
                    lineTo(cx - r * 0.866f, cy + r * 0.5f)
                    lineTo(cx - r * 0.866f, cy - r * 0.5f)
                    close()
                }
                drawPath(
                    path = hex,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF454550), Color(0xFF1F1F26))
                    )
                )
                drawPath(
                    path = hex,
                    color = Color(0xFF6B6B78),
                    style = Stroke(width = 1.8f, join = StrokeJoin.Round)
                )
                // Inner glowing red core
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(CrimsonBright, CrimsonPrimary.copy(alpha = 0.25f), Color.Transparent)
                    ),
                    radius = r * 0.48f,
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = CrimsonBright,
                    radius = r * 0.16f,
                    center = Offset(cx, cy)
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = deviceLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = buildString {
                    if (hopNumber != null) append("Hop #$hopNumber • ")
                    append(fmt.format(Date(hopTimestamp)))
                },
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun DiagonalCrimsonArrow(pointingRight: Boolean) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = 52.dp)
    ) {
        val startX = if (pointingRight) size.width * 0.2f else size.width * 0.8f
        val endX = if (pointingRight) size.width * 0.8f else size.width * 0.2f
        val startY = 4f
        val endY = size.height - 6f

        // Crimson arrow shaft with glow
        drawLine(
            color = CrimsonPrimary.copy(alpha = 0.35f),
            start = Offset(startX, startY),
            end = Offset(endX, endY),
            strokeWidth = 10f,
            cap = StrokeCap.Round
        )
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(CrimsonDark, CrimsonBright),
                start = Offset(startX, startY),
                end = Offset(endX, endY)
            ),
            start = Offset(startX, startY),
            end = Offset(endX, endY),
            strokeWidth = 4.5f,
            cap = StrokeCap.Round
        )

        // Arrowhead
        val dx = endX - startX
        val dy = endY - startY
        val angle = kotlin.math.atan2(dy.toDouble(), dx.toDouble())
        val headLen = 18.0
        val angle1 = angle - Math.toRadians(28.0)
        val angle2 = angle + Math.toRadians(28.0)

        val headPath = Path().apply {
            moveTo(endX, endY)
            lineTo(
                (endX - headLen * kotlin.math.cos(angle1)).toFloat(),
                (endY - headLen * kotlin.math.sin(angle1)).toFloat()
            )
            moveTo(endX, endY)
            lineTo(
                (endX - headLen * kotlin.math.cos(angle2)).toFloat(),
                (endY - headLen * kotlin.math.sin(angle2)).toFloat()
            )
        }
        drawPath(
            path = headPath,
            color = CrimsonBright,
            style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun InternetGatewayStatusCard(
    uploadStatus: GatewayUploadStatus?,
    isOnline: Boolean
) {
    val (statusLabel, indicatorColor) = when (uploadStatus) {
        GatewayUploadStatus.UPLOADED -> "[DELIVERED]" to SuccessGreen
        GatewayUploadStatus.UPLOADING -> "[UPLOADING]" to WarningAmber
        GatewayUploadStatus.PENDING_UPLOAD,
        GatewayUploadStatus.RETRY_PENDING ->
            (if (isOnline) "[QUEUED SYNC]" else "[WAITING INTERNET]") to WarningAmber
        GatewayUploadStatus.UPLOAD_FAILED -> "[UPLOAD FAILED]" to CrimsonBright
        GatewayUploadStatus.NOT_ELIGIBLE, null ->
            (if (isOnline) "[GATEWAY STANDBY]" else "[OFFLINE MESH ONLY]") to TextMuted
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .shadow(14.dp, RoundedCornerShape(14.dp), spotColor = CrimsonPrimary)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF23080B), Color(0xFF150406))
                )
            )
            .border(1.5.dp, CrimsonBorder, RoundedCornerShape(14.dp))
            .padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "INTERNET\nGATEWAY",
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 17.sp,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = statusLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = indicatorColor
            )
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .height(1.dp)
                    .background(CoalBorder)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "STATUS TRACKING",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                color = TextSecondary
            )
        }

        // Glowing gateway indicator dot
        Box(
            modifier = Modifier
                .size(16.dp)
                .shadow(10.dp, CircleShape, spotColor = indicatorColor)
                .clip(CircleShape)
                .background(indicatorColor)
        )
    }
}
