package com.resqmesh.app.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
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
import com.resqmesh.app.network.MeshForegroundService
import com.resqmesh.app.network.MeshMessageRelay
import com.resqmesh.app.network.NearbyMeshTransport
import com.resqmesh.app.network.NearbyPermissionManager
import com.resqmesh.app.ui.theme.CoalBlack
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
import kotlinx.coroutines.launch

/**
 * Screen 1 — SOS Home (Crimson & Coal Style 1 Reference).
 *
 * Exact visual match:
 * - RESQMESH branding at top with subtle glow.
 * - Large central circular layered crimson SOS button with pulsing glow rings.
 * - Disaster category dropdown: Earthquake, Flood, Fire, Accident, Other.
 * - Optional descriptive text field.
 * - Large red SEND ALERT button with emergency icon.
 * - Immediate SOS tap on big button or Send Alert.
 * - Never blocks without GPS or Internet.
 * - On send success, invokes onSosBroadcastSuccess(messageId) to navigate to Mesh Journey.
 */
@Composable
fun SosHomeScreen(
    relay: MeshMessageRelay,
    onSosBroadcastSuccess: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val transport = relay.transport as? NearbyMeshTransport
    val connectionState by transport?.connectionState?.collectAsState()
        ?: remember { mutableStateOf(null) }

    // Categories matching prompt & reference
    val disasterCategories = remember {
        listOf("Earthquake", "Flood", "Fire", "Accident", "Other")
    }

    var selectedCategory by remember { mutableStateOf("Earthquake") }
    var categoryDropdownExpanded by remember { mutableStateOf(false) }
    var descriptiveText by remember { mutableStateOf("") }

    var coordinates by remember { mutableStateOf<Coordinates?>(null) }
    var isBroadcasting by remember { mutableStateOf(false) }
    var broadcastNotice by remember { mutableStateOf<String?>(null) }

    // Location permission request (one-time silent request on screen display)
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        coordinates = DeviceLocationHelper.getLastKnownCoordinates(context)
    }

    LaunchedEffect(Unit) {
        if (!DeviceLocationHelper.hasLocationPermission(context)) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        } else {
            coordinates = DeviceLocationHelper.getLastKnownCoordinates(context)
        }

        // Automatic mesh operation: Ensure Nearby advertising & discovery + foreground service are active
        if (NearbyPermissionManager.hasAllPermissions(context)) {
            MeshForegroundService.startIfPermitted(context)
            transport?.connectionManager?.let { mgr ->
                if (!mgr.connectionState.value.isAdvertising) {
                    launch { mgr.startAdvertising() }
                }
                if (!mgr.connectionState.value.isDiscovering) {
                    launch { mgr.startDiscovery() }
                }
            }
        }
    }

    val localSenderId = remember(connectionState?.localEndpointName) {
        val name = connectionState?.localEndpointName
        if (!name.isNullOrBlank()) name else "Node-${android.os.Build.MODEL.take(6)}"
    }

    val triggerBroadcast: () -> Unit = {
        if (!isBroadcasting) {
            isBroadcasting = true
            broadcastNotice = null

            // Map selected category to domain EmergencyType
            val emergencyType = when (selectedCategory) {
                "Earthquake", "Flood" -> EmergencyType.NATURAL_DISASTER
                "Fire" -> EmergencyType.FIRE
                "Accident" -> EmergencyType.ACCIDENT
                else -> EmergencyType.SOS
            }

            scope.launch {
                try {
                    val record = relay.createAndBroadcastSOS(
                        senderId = localSenderId,
                        emergencyType = emergencyType,
                        message = descriptiveText.trim().ifEmpty { null },
                        latitude = coordinates?.latitude,
                        longitude = coordinates?.longitude,
                        priority = EmergencyPriority.CRITICAL
                    )
                    isBroadcasting = false
                    onSosBroadcastSuccess(record.message.messageId)
                } catch (e: Exception) {
                    broadcastNotice = "Broadcast notice: ${e.message ?: "Retrying via mesh..."}"
                    isBroadcasting = false
                }
            }
        }
    }

    // Concentric pulsing glow animation for central SOS button
    val infiniteTransition = rememberInfiniteTransition(label = "SosPulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "PulseScale"
    )
    val glowAlpha by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "GlowAlpha"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF280508),
                        CoalBlack,
                        CoalBlack
                    ),
                    start = androidx.compose.ui.geometry.Offset(0f, 0f),
                    end = androidx.compose.ui.geometry.Offset(900f, 1200f)
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // --- 1. RESQMESH Top Branding (Match Reference) ---
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "RESQ",
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
                color = TextPrimary
            )
            Text(
                text = "MESH",
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
                color = CrimsonPrimary
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        // --- 2. Central Layered Circular Crimson SOS Button ---
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(230.dp)
                .clickable { triggerBroadcast() }
        ) {
            // Layer 1: Ambient outer crimson glow ring
            Box(
                modifier = Modifier
                    .size((220 * pulseScale).dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                CrimsonPrimary.copy(alpha = glowAlpha),
                                Color.Transparent
                            )
                        )
                    )
            )

            // Layer 2: Deep coal/crimson outer border chassis
            Box(
                modifier = Modifier
                    .size(190.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF2A080B),
                                Color(0xFF140305)
                            )
                        )
                    )
                    .border(
                        width = 3.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                CrimsonBorder,
                                Color(0xFF1E0507)
                            )
                        ),
                        shape = CircleShape
                    )
            )

            // Layer 3: Inner recessed dark metallic ring
            Box(
                modifier = Modifier
                    .size(156.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color(0xFF1B0305),
                                Color(0xFF090102)
                            )
                        )
                    )
                    .border(
                        width = 1.5.dp,
                        color = CrimsonDark.copy(alpha = 0.6f),
                        shape = CircleShape
                    )
            )

            // Layer 4: The 3D Tactile Crimson Button Core
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(136.dp)
                    .shadow(elevation = 16.dp, shape = CircleShape, spotColor = CrimsonBright)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                CrimsonBright,
                                CrimsonPrimary,
                                CrimsonDark
                            )
                        )
                    )
                    .border(
                        width = 2.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFFFF6B70),
                                CrimsonPrimary,
                                Color(0xFF4A0004)
                            )
                        ),
                        shape = CircleShape
                    )
            ) {
                if (isBroadcasting) {
                    CircularProgressIndicator(
                        color = TextPrimary,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(36.dp)
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "SOS",
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp,
                            color = TextPrimary
                        )
                        Text(
                            text = "TAP TO ACTIVATE",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = Color(0xFFFFD4D6)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        // --- 3. Disaster Category Dropdown (Match Reference) ---
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "DISASTER CATEGORY",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))

            Box(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CoalDark)
                        .border(1.dp, CoalBorder, RoundedCornerShape(12.dp))
                        .clickable { categoryDropdownExpanded = !categoryDropdownExpanded }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = selectedCategory,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "▼",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }

                DropdownMenu(
                    expanded = categoryDropdownExpanded,
                    onDismissRequest = { categoryDropdownExpanded = false },
                    modifier = Modifier
                        .background(CoalElevated)
                        .border(1.dp, CoalBorder, RoundedCornerShape(8.dp))
                ) {
                    disasterCategories.forEach { category ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = category,
                                    fontSize = 14.sp,
                                    color = if (selectedCategory == category) CrimsonPrimary else TextPrimary,
                                    fontWeight = if (selectedCategory == category) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                selectedCategory = category
                                categoryDropdownExpanded = false
                            }
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // --- 4. Descriptive Text Input (Match Reference) ---
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "DESCRIPTIVE TEXT",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = descriptiveText,
                onValueChange = {
                    if (it.length <= EmergencyMessage.MAX_MESSAGE_LENGTH) {
                        descriptiveText = it
                    }
                },
                placeholder = {
                    Text(
                        text = "Write your description text and to send description.",
                        fontSize = 13.sp,
                        color = TextMuted
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = CoalDark,
                    unfocusedContainerColor = CoalDark,
                    focusedBorderColor = CrimsonPrimary,
                    unfocusedBorderColor = CoalBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                )
            )
        }

        Spacer(modifier = Modifier.height(26.dp))

        // --- 5. SEND ALERT Action Button (Match Reference) ---
        Button(
            onClick = { triggerBroadcast() },
            enabled = !isBroadcasting,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = CrimsonPrimary,
                contentColor = TextPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .shadow(elevation = 12.dp, shape = RoundedCornerShape(14.dp), spotColor = CrimsonBright)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            CrimsonDark,
                            CrimsonPrimary,
                            CrimsonBright
                        )
                    ),
                    shape = RoundedCornerShape(14.dp)
                )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SEND ALERT",
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "▲",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
        }

        // Location Telemetry Status Pill
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(
                        if (coordinates != null) SuccessGreen else WarningAmber,
                        CircleShape
                    )
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (coordinates != null) "GPS: ${DeviceLocationHelper.formatCoordinates(coordinates)}"
                else "LOCATION UNAVAILABLE (Sending without GPS)",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = if (coordinates != null) SuccessGreen else TextMuted
            )
        }

        if (broadcastNotice != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = broadcastNotice ?: "",
                fontSize = 11.sp,
                color = WarningAmber
            )
        }
    }
}
