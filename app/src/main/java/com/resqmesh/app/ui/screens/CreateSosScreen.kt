package com.resqmesh.app.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.resqmesh.app.domain.model.Coordinates
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.network.MeshMessageRelay
import com.resqmesh.app.network.NearbyMeshTransport
import com.resqmesh.app.ui.components.IconLocationPin
import com.resqmesh.app.ui.components.PriorityBadge
import com.resqmesh.app.ui.components.SectionHeader
import com.resqmesh.app.ui.theme.EmergencyRed
import com.resqmesh.app.ui.theme.EmergencyRedContainer
import com.resqmesh.app.ui.theme.EmergencyRedGlow
import com.resqmesh.app.ui.theme.InfoBlue
import com.resqmesh.app.ui.theme.ResQDarkBg
import com.resqmesh.app.ui.theme.ResQOutline
import com.resqmesh.app.ui.theme.ResQSurface
import com.resqmesh.app.ui.theme.ResQSurfaceBorder
import com.resqmesh.app.ui.theme.ResQSurfaceElevated
import com.resqmesh.app.ui.theme.SuccessGreen
import com.resqmesh.app.ui.theme.TextMuted
import com.resqmesh.app.ui.theme.TextPrimary
import com.resqmesh.app.ui.theme.TextSecondary
import com.resqmesh.app.ui.theme.WarningAmber
import com.resqmesh.app.ui.util.DeviceLocationHelper
import kotlinx.coroutines.launch

@Composable
fun CreateSosScreen(
    relay: MeshMessageRelay,
    onSosBroadcastSuccess: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val transport = relay.transport as? NearbyMeshTransport
    val connectionState by transport?.connectionState?.collectAsState()
        ?: remember { mutableStateOf(null) }

    var selectedType by remember { mutableStateOf(EmergencyType.SOS) }
    var messageText by remember { mutableStateOf("") }
    var coordinates by remember { mutableStateOf<Coordinates?>(null) }
    var isCheckingLocation by remember { mutableStateOf(false) }
    var isBroadcasting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var locationPermissionRequested by remember { mutableStateOf(false) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        isCheckingLocation = true
        coordinates = DeviceLocationHelper.getLastKnownCoordinates(context)
        isCheckingLocation = false
    }

    // Check location fix on open; request location permission once if not granted
    LaunchedEffect(Unit) {
        if (!DeviceLocationHelper.hasLocationPermission(context) && !locationPermissionRequested) {
            locationPermissionRequested = true
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        } else {
            isCheckingLocation = true
            coordinates = DeviceLocationHelper.getLastKnownCoordinates(context)
            isCheckingLocation = false
        }
    }

    val localSenderId = remember(connectionState?.localEndpointName) {
        val name = connectionState?.localEndpointName
        if (!name.isNullOrBlank()) name else "Node-${android.os.Build.MODEL.take(6)}"
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ResQDarkBg)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp)
    ) {
        // 1. Header Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(EmergencyRedContainer, RoundedCornerShape(12.dp))
                    .border(1.dp, EmergencyRed, RoundedCornerShape(12.dp))
                    .padding(16.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .background(EmergencyRed, CircleShape)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "AUTHOR EMERGENCY BROADCAST",
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp,
                            color = EmergencyRedGlow,
                            letterSpacing = 0.5.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "This beacon will propagate across all reachable mesh nodes. Nearby gateway nodes will uplink it to emergency services.",
                        fontSize = 11.sp,
                        color = TextPrimary,
                        lineHeight = 15.sp
                    )
                }
            }
        }

        // 2. Emergency Type Selection Grid
        item {
            SectionHeader(title = "1. SELECT EMERGENCY CATEGORY", statusColor = EmergencyRed)
            Spacer(modifier = Modifier.height(6.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val types = EmergencyType.entries
                val rows = types.chunked(2)
                rows.forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { type ->
                            EmergencyTypeTile(
                                type = type,
                                isSelected = selectedType == type,
                                onSelect = { selectedType = type },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 3. Optional Emergency Message Field
        item {
            SectionHeader(title = "2. EMERGENCY DESCRIPTION (OPTIONAL)", statusColor = InfoBlue)
            Spacer(modifier = Modifier.height(6.dp))

            OutlinedTextField(
                value = messageText,
                onValueChange = {
                    if (it.length <= EmergencyMessage.MAX_MESSAGE_LENGTH) {
                        messageText = it
                    }
                },
                placeholder = {
                    Text(
                        text = "e.g., Trapped on 2nd floor, water rising rapidly, 3 people including child...",
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ResQSurface,
                    unfocusedContainerColor = ResQSurface,
                    focusedBorderColor = InfoBlue,
                    unfocusedBorderColor = ResQSurfaceBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                supportingText = {
                    Text(
                        text = "${messageText.length} / ${EmergencyMessage.MAX_MESSAGE_LENGTH} characters",
                        fontSize = 10.sp,
                        color = TextMuted,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End
                    )
                }
            )
        }

        // 4. GPS & Location Acquisition Card
        item {
            SectionHeader(title = "3. SENSOR LOCATION STATUS", statusColor = if (coordinates != null) SuccessGreen else WarningAmber)
            Spacer(modifier = Modifier.height(6.dp))

            Card(
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = androidx.compose.ui.graphics.SolidColor(
                        if (coordinates != null) SuccessGreen.copy(alpha = 0.5f) else WarningAmber.copy(alpha = 0.5f)
                    )
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconLocationPin(
                                tint = if (coordinates != null) SuccessGreen else WarningAmber,
                                size = 20.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = if (coordinates != null) "HARDWARE GPS ACQUIRED" else "LOCATION UNAVAILABLE",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (coordinates != null) SuccessGreen else WarningAmber
                                )
                                Text(
                                    text = DeviceLocationHelper.formatCoordinates(coordinates),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextPrimary
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                if (!DeviceLocationHelper.hasLocationPermission(context)) {
                                    locationPermissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                } else {
                                    isCheckingLocation = true
                                    coordinates = DeviceLocationHelper.getLastKnownCoordinates(context)
                                    isCheckingLocation = false
                                }
                            },
                            enabled = !isCheckingLocation,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            if (isCheckingLocation) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 2.dp,
                                    color = TextPrimary
                                )
                            } else {
                                Text(
                                    text = if (!DeviceLocationHelper.hasLocationPermission(context)) "Enable GPS" else "Refresh",
                                    fontSize = 11.sp,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    if (coordinates == null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Location helps emergency responders pinpoint your physical coordinates. If unavailable or denied, alert will broadcast with LOCATION UNAVAILABLE without blocking transmission.",
                            fontSize = 10.sp,
                            color = WarningAmber,
                            lineHeight = 14.sp
                        )
                    }
                }
            }
        }

        // 5. Pre-broadcast Review Summary Card
        item {
            SectionHeader(title = "4. REVIEW & BROADCAST", statusColor = EmergencyRed)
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "Priority Level:", fontSize = 11.sp, color = TextSecondary)
                        PriorityBadge(priority = selectedType.defaultPriority)
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = "Originating Node:", fontSize = 11.sp, color = TextSecondary)
                        Text(
                            text = localSenderId,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = "Target Relays:", fontSize = 11.sp, color = TextSecondary)
                        Text(
                            text = "${EmergencyMessage.DEFAULT_MAX_HOPS} Mesh Hops (TTL: 24h)",
                            fontSize = 11.sp,
                            color = TextPrimary
                        )
                    }

                    if (errorMessage != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = errorMessage ?: "",
                            fontSize = 11.sp,
                            color = EmergencyRed,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Final Action Trigger (Debounced)
                    Button(
                        onClick = {
                            if (!isBroadcasting) {
                                isBroadcasting = true
                                errorMessage = null
                                scope.launch {
                                    try {
                                        val record = relay.createAndBroadcastSOS(
                                            senderId = localSenderId,
                                            emergencyType = selectedType,
                                            message = messageText.trim().ifEmpty { null },
                                            latitude = coordinates?.latitude,
                                            longitude = coordinates?.longitude,
                                            priority = selectedType.defaultPriority
                                        )
                                        onSosBroadcastSuccess(record.message.messageId)
                                    } catch (e: Exception) {
                                        errorMessage = "Broadcast failed: ${e.message}"
                                        isBroadcasting = false
                                    }
                                }
                            }
                        },
                        enabled = !isBroadcasting,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmergencyRed,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        if (isBroadcasting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Broadcasting to Mesh...", fontWeight = FontWeight.Bold)
                        } else {
                            Text(
                                text = "🚨 CONFIRM & BROADCAST SOS",
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = onCancel,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = "Cancel Alert", fontSize = 12.sp, color = TextMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmergencyTypeTile(
    type: EmergencyType,
    isSelected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (isSelected) EmergencyRed else ResQSurfaceBorder
    val bgColor = if (isSelected) EmergencyRedContainer else ResQSurface

    Box(
        modifier = modifier
            .background(bgColor, RoundedCornerShape(10.dp))
            .border(if (isSelected) 2.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable { onSelect() }
            .padding(12.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = type.name.replace('_', ' '),
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = if (isSelected) Color.White else TextPrimary
                )

                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            when (type.defaultPriority) {
                                EmergencyPriority.CRITICAL -> EmergencyRed
                                EmergencyPriority.HIGH -> WarningAmber
                                EmergencyPriority.MEDIUM -> InfoBlue
                                EmergencyPriority.LOW -> SuccessGreen
                            },
                            CircleShape
                        )
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "${type.defaultPriority.name} PRIORITY",
                fontSize = 9.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = if (isSelected) TextPrimary else TextMuted
            )
        }
    }
}
