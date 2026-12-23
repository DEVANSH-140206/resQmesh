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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.MessageRecord
import com.resqmesh.app.domain.repository.EmergencyMessageRepository
import com.resqmesh.app.ui.components.EmergencyTypeBadge
import com.resqmesh.app.ui.components.EmptyStateCard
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
import com.resqmesh.app.ui.theme.TextMuted
import com.resqmesh.app.ui.theme.TextPrimary
import com.resqmesh.app.ui.theme.TextSecondary
import com.resqmesh.app.ui.util.DeviceLocationHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AlertsScreen(
    repository: EmergencyMessageRepository,
    onAlertClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val allRecords by repository.observeRecords().collectAsState(initial = emptyList())

    var selectedPriorityFilter by remember { mutableStateOf<EmergencyPriority?>(null) }
    var selectedOriginFilter by remember { mutableStateOf<MessageOrigin?>(null) }

    val filteredRecords = remember(allRecords, selectedPriorityFilter, selectedOriginFilter) {
        allRecords.filter { record ->
            val matchesPriority = selectedPriorityFilter == null || record.message.priority == selectedPriorityFilter
            val matchesOrigin = selectedOriginFilter == null || record.origin == selectedOriginFilter
            matchesPriority && matchesOrigin
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ResQDarkBg)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp)
    ) {
        // 1. Header & Telemetry Summary
        item {
            Column {
                Text(
                    text = "EMERGENCY ALERT LOG",
                    fontWeight = FontWeight.Black,
                    fontSize = 14.sp,
                    color = TextPrimary,
                    letterSpacing = 0.5.sp
                )
                Text(
                    text = "Persisted in Room database • Multi-hop mesh deduplicated records",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        }

        // 2. Filter Bar
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Priority Filters
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedPriorityFilter == null,
                            onClick = { selectedPriorityFilter = null },
                            label = { Text("All Priorities (${allRecords.size})", fontSize = 11.sp) },
                            colors = filterChipColors()
                        )
                    }
                    items(EmergencyPriority.entries) { priority ->
                        val count = remember(allRecords) { allRecords.count { it.message.priority == priority } }
                        FilterChip(
                            selected = selectedPriorityFilter == priority,
                            onClick = {
                                selectedPriorityFilter = if (selectedPriorityFilter == priority) null else priority
                            },
                            label = { Text("${priority.name} ($count)", fontSize = 11.sp) },
                            colors = filterChipColors()
                        )
                    }
                }

                // Origin Filters
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedOriginFilter == null,
                            onClick = { selectedOriginFilter = null },
                            label = { Text("All Origins", fontSize = 11.sp) },
                            colors = filterChipColors()
                        )
                    }
                    items(MessageOrigin.entries) { origin ->
                        val count = remember(allRecords) { allRecords.count { it.origin == origin } }
                        FilterChip(
                            selected = selectedOriginFilter == origin,
                            onClick = {
                                selectedOriginFilter = if (selectedOriginFilter == origin) null else origin
                            },
                            label = {
                                Text(if (origin == MessageOrigin.CREATED_LOCALLY) "Local ($count)" else "Relayed ($count)", fontSize = 11.sp)
                            },
                            colors = filterChipColors()
                        )
                    }
                }
            }
        }

        // 3. Alerts Counter Strip
        item {
            SectionHeader(
                title = "MATCHING ALERTS (${filteredRecords.size})",
                statusColor = if (filteredRecords.isNotEmpty()) EmergencyRed else TextMuted
            )
        }

        // 4. Alert Cards List
        if (filteredRecords.isEmpty()) {
            item {
                EmptyStateCard(
                    title = if (allRecords.isEmpty()) "No Emergency Alerts Stored" else "No Alerts Match Filter",
                    description = if (allRecords.isEmpty()) {
                        "When your device authors an SOS or receives a mesh broadcast from a peer, it is persistently logged here."
                    } else {
                        "Adjust or clear the priority/origin filters above to inspect other stored emergency broadcasts."
                    }
                )
            }
        } else {
            items(filteredRecords, key = { it.message.messageId }) { record ->
                AlertRecordCard(
                    record = record,
                    onClick = { onAlertClick(record.message.messageId) }
                )
            }
        }
    }
}

@Composable
private fun AlertRecordCard(
    record: MessageRecord,
    onClick: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US) }
    val formattedTime = remember(record.message.timestamp) {
        formatter.format(Date(record.message.timestamp))
    }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = ResQSurface),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = androidx.compose.ui.graphics.SolidColor(
                if (record.message.priority == EmergencyPriority.CRITICAL) {
                    EmergencyRed.copy(alpha = 0.5f)
                } else {
                    ResQSurfaceBorder
                }
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Badges row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PriorityBadge(priority = record.message.priority)
                    EmergencyTypeBadge(type = record.message.emergencyType)
                    OriginBadge(origin = record.origin)
                }

                StatusBadge(status = record.deliveryStatus)
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Message text
            Text(
                text = record.message.message ?: "Emergency beacon broadcast without additional notes",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
                lineHeight = 18.sp
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Location Coordinates
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "GPS: ",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextMuted
                )
                Text(
                    text = DeviceLocationHelper.formatCoordinates(record.message.coordinates),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (record.message.hasLocation) InfoBlue else TextMuted
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Telemetry Footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ID: ${record.message.messageId.take(8)}... | Sender: ${record.message.senderId.take(10)}",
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

@Composable
private fun filterChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = ResQSurface,
    labelColor = TextSecondary,
    selectedContainerColor = ResQSurfaceElevated,
    selectedLabelColor = TextPrimary
)
