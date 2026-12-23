package com.resqmesh.app.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.resqmesh.app.domain.model.MessageRecord
import com.resqmesh.app.domain.repository.EmergencyMessageRepository
import com.resqmesh.app.ui.components.EmergencyTypeBadge
import com.resqmesh.app.ui.components.IconLocationPin
import com.resqmesh.app.ui.components.OriginBadge
import com.resqmesh.app.ui.components.PriorityBadge
import com.resqmesh.app.ui.components.SectionHeader
import com.resqmesh.app.ui.components.StatusBadge
import com.resqmesh.app.ui.theme.EmergencyRed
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
import com.resqmesh.app.ui.util.DeviceLocationHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AlertDetailScreen(
    messageId: String,
    repository: EmergencyMessageRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val allRecords by repository.observeRecords().collectAsState(initial = emptyList())
    val record: MessageRecord? = remember(allRecords, messageId) {
        allRecords.firstOrNull { it.message.messageId == messageId }
    }

    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC")
    } }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ResQDarkBg)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp)
    ) {
        if (record == null) {
            item {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = ResQSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Alert Not Found",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "The requested message ID ($messageId) does not exist in local Room storage.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(onClick = onBack) {
                            Text("Return to Alerts")
                        }
                    }
                }
            }
        } else {
            val message = record.message

            // 1. Header Card with Type and Priority
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ResQSurface),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = androidx.compose.ui.graphics.SolidColor(
                            if (message.priority == com.resqmesh.app.domain.model.EmergencyPriority.CRITICAL) {
                                EmergencyRed.copy(alpha = 0.6f)
                            } else {
                                ResQSurfaceBorder
                            }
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
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PriorityBadge(priority = message.priority)
                                EmergencyTypeBadge(type = message.emergencyType)
                                OriginBadge(origin = record.origin)
                            }

                            StatusBadge(status = record.deliveryStatus)
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Text(
                            text = "EMERGENCY BROADCAST MESSAGE",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp,
                            color = TextMuted
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = message.message ?: "Standard Emergency Beacon — No custom text supplied by author.",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            lineHeight = 22.sp
                        )
                    }
                }
            }

            // 2. Geographic Sensor Coordinates Card
            item {
                SectionHeader(title = "GEOGRAPHIC SENSOR FIX", statusColor = if (message.hasLocation) SuccessGreen else WarningAmber)
                Spacer(modifier = Modifier.height(6.dp))

                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = ResQSurface),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = androidx.compose.ui.graphics.SolidColor(
                            if (message.hasLocation) SuccessGreen.copy(alpha = 0.5f) else ResQSurfaceBorder
                        )
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconLocationPin(
                                tint = if (message.hasLocation) SuccessGreen else WarningAmber,
                                size = 20.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = if (message.hasLocation) "EMERGENCY COORDINATES" else "LOCATION UNAVAILABLE",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (message.hasLocation) SuccessGreen else WarningAmber
                                )
                                Text(
                                    text = DeviceLocationHelper.formatCoordinates(message.coordinates),
                                    fontSize = 13.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                            }
                        }

                        if (!message.hasLocation) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "The originating device did not have a valid GPS/cellular fix at the time of authoring. In accordance with safety protocol, the alert was broadcast without spatial coordinates.",
                                fontSize = 10.sp,
                                color = TextMuted,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }
            }

            // 3. Multi-Hop Mesh Propagation Telemetry
            item {
                SectionHeader(title = "MESH RELAY TELEMETRY", statusColor = InfoBlue)
                Spacer(modifier = Modifier.height(6.dp))

                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = ResQSurface),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        DetailRow(label = "Hop Distance", value = "${message.hopCount} / ${message.maxHops} maximum hops")
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)

                        DetailRow(label = "Originating Sender ID", value = message.senderId, isMonospace = true)
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)

                        DetailRow(label = "Origin Classification", value = record.origin.name)
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)

                        DetailRow(
                            label = "Created Timestamp",
                            value = "${dateFormatter.format(Date(message.timestamp))} (${message.timestamp})"
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)

                        DetailRow(
                            label = "Expires Timestamp",
                            value = "${dateFormatter.format(Date(message.expiresAt))} (TTL 24h)"
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)

                        DetailRow(label = "Transmission Status", value = record.deliveryStatus.name)
                        DetailRow(label = "Transmission Attempts", value = "${record.attemptCount}")

                        if (record.lastFailureReason != null) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)
                            DetailRow(label = "Last Failure Reason", value = record.lastFailureReason)
                        }
                    }
                }
            }

            // 4. Message UUID & Audit Metadata
            item {
                SectionHeader(title = "IDENTIFIERS & AUDIT TRAIL", statusColor = TextMuted)
                Spacer(modifier = Modifier.height(6.dp))

                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = ResQSurfaceElevated),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(text = "FULL MESSAGE UUID", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = message.messageId,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = InfoBlue
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "Disclaimer: Mesh relay transfer to a peer node verifies RF transport transmission, not final victim recovery.",
                            fontSize = 10.sp,
                            color = TextMuted,
                            lineHeight = 14.sp
                        )
                    }
                }
            }

            // 5. Back Button
            item {
                OutlinedButton(
                    onClick = onBack,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("← Return to Alerts", fontSize = 12.sp, color = TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    isMonospace: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = TextSecondary
        )
        Text(
            text = value,
            fontSize = 11.sp,
            fontFamily = if (isMonospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
    }
}
