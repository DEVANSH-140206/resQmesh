package com.resqmesh.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.resqmesh.app.gateway.model.GatewayRole
import com.resqmesh.app.gateway.service.GatewayUploadManager
import com.resqmesh.app.network.NearbyConnectionState
import com.resqmesh.app.network.NearbyMeshTransport
import com.resqmesh.app.network.NearbyPermissionManager
import com.resqmesh.app.network.NearbyRadioManager
import com.resqmesh.app.ui.components.IconSettings
import com.resqmesh.app.ui.components.SectionHeader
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

@Composable
fun SettingsScreen(
    transport: NearbyMeshTransport?,
    gatewayManager: GatewayUploadManager?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val connectionState by transport?.connectionState?.collectAsState()
        ?: remember { mutableStateOf(NearbyConnectionState()) }

    var permissionsGranted by remember { mutableStateOf(NearbyPermissionManager.hasAllPermissions(context)) }
    var locationPermissionGranted by remember { mutableStateOf(DeviceLocationHelper.hasLocationPermission(context)) }
    var notificationPermissionGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }
    var radioStatus by remember { mutableStateOf(NearbyRadioManager.checkRadioStatus(context)) }

    val nearbyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        permissionsGranted = results.values.all { it }
        radioStatus = NearbyRadioManager.checkRadioStatus(context)
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        locationPermissionGranted = results.values.any { it }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        notificationPermissionGranted = isGranted
    }

    LaunchedEffect(Unit) {
        permissionsGranted = NearbyPermissionManager.hasAllPermissions(context)
        locationPermissionGranted = DeviceLocationHelper.hasLocationPermission(context)
        radioStatus = NearbyRadioManager.checkRadioStatus(context)
    }

    val currentRole = gatewayManager?.roleRepository?.getRole() ?: GatewayRole.NORMAL_NODE

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ResQDarkBg)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp)
    ) {
        // 1. Device & Mesh Identity Card
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "DEVICE & MESH IDENTITY",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.5.sp,
                        color = TextPrimary
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    SettingInfoRow(
                        label = "Local Mesh Node ID",
                        value = connectionState.localEndpointName.ifBlank { "Node-${Build.MODEL.take(6)}" },
                        isMonospace = true
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)

                    SettingInfoRow(
                        label = "Device Hardware",
                        value = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})"
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)

                    SettingInfoRow(
                        label = "Current Mesh Role",
                        value = if (currentRole == GatewayRole.GATEWAY_NODE) "Gateway Node (Active Uplink)" else "Standard Mesh Peer Node"
                    )
                }
            }
        }

        // 2. Permission Readiness & Privacy Policy
        item {
            SectionHeader(title = "PERMISSIONS & AUTHORIZATIONS", statusColor = if (permissionsGranted) SuccessGreen else WarningAmber)
            Spacer(modifier = Modifier.height(6.dp))

            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = androidx.compose.ui.graphics.SolidColor(
                        if (permissionsGranted) SuccessGreen.copy(alpha = 0.5f) else WarningAmber.copy(alpha = 0.5f)
                    )
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    // Nearby Permissions
                    PermissionStatusRow(
                        title = "Nearby P2P Permissions",
                        description = "Bluetooth scan, advertise, connect & nearby Wi-Fi devices for offline communication.",
                        isGranted = permissionsGranted,
                        onGrant = {
                            val missing = NearbyPermissionManager.getMissingPermissions(context).toTypedArray()
                            if (missing.isNotEmpty()) {
                                nearbyPermissionLauncher.launch(missing)
                            } else {
                                permissionsGranted = true
                            }
                        }
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = ResQSurfaceBorder)

                    // Location Permission
                    PermissionStatusRow(
                        title = "Location Access (SOS Sensor Fix)",
                        description = "Queried strictly when you author an emergency SOS. Never tracked continuously or in background.",
                        isGranted = locationPermissionGranted,
                        onGrant = {
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                    )

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = ResQSurfaceBorder)

                        // Notification Permission
                        PermissionStatusRow(
                            title = "Emergency Notifications",
                            description = "Alerts you immediately when incoming high-priority SOS alerts are received from nearby peers.",
                            isGranted = notificationPermissionGranted,
                            onGrant = {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        )
                    }
                }
            }
        }

        // 3. Hardware Radios State
        item {
            SectionHeader(title = "HARDWARE RADIO READINESS", statusColor = if (radioStatus.isReady) SuccessGreen else WarningAmber)
            Spacer(modifier = Modifier.height(6.dp))

            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurface),
                border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    RadioRow(label = "Bluetooth Adapter", isEnabled = radioStatus.isBluetoothEnabled)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)

                    RadioRow(
                        label = "Wi-Fi Adapter",
                        isEnabled = radioStatus.isWifiEnabled,
                        statusText = if (!radioStatus.isWifiAvailable) "UNKNOWN" else null
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ResQSurfaceBorder)

                    RadioRow(label = "Location Services / GPS", isEnabled = radioStatus.isLocationEnabled)

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = {
                            radioStatus = NearbyRadioManager.checkRadioStatus(context)
                            permissionsGranted = NearbyPermissionManager.hasAllPermissions(context)
                            locationPermissionGranted = DeviceLocationHelper.hasLocationPermission(context)
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Re-scan Radio Hardware", fontSize = 11.sp, color = TextPrimary)
                    }
                }
            }
        }

        // 4. App Information & Architecture Card
        item {
            SectionHeader(title = "APPLICATION SYSTEM INFO", statusColor = InfoBlue)
            Spacer(modifier = Modifier.height(6.dp))

            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ResQSurfaceElevated),
                border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(ResQSurfaceBorder)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SettingInfoRow(label = "Application", value = "ResQMesh Tactical Dispatch")
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = ResQSurfaceBorder)

                    SettingInfoRow(label = "Package", value = "com.resqmesh.app", isMonospace = true)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = ResQSurfaceBorder)

                    SettingInfoRow(label = "Transport Protocol", value = "Google Nearby Connections 19.3.0 (P2P_CLUSTER)")
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = ResQSurfaceBorder)

                    SettingInfoRow(label = "Persistence Engine", value = "Room SQLite Database (Crash Durable)")
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = ResQSurfaceBorder)

                    SettingInfoRow(label = "Target Platform", value = "Android 17 (API 37) | minSdk: 23")
                }
            }
        }
    }
}

@Composable
private fun SettingInfoRow(
    label: String,
    value: String,
    isMonospace: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 11.sp, color = TextSecondary)
        Text(
            text = value,
            fontSize = 11.sp,
            fontFamily = if (isMonospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    description: String,
    isGranted: Boolean,
    onGrant: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(if (isGranted) SuccessGreen else WarningAmber, CircleShape)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = TextPrimary
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                fontSize = 10.sp,
                color = TextMuted,
                lineHeight = 14.sp
            )
        }

        if (!isGranted) {
            Button(
                onClick = onGrant,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = InfoBlue)
            ) {
                Text("Grant", fontSize = 11.sp)
            }
        } else {
            Text(
                text = "GRANTED",
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                color = SuccessGreen
            )
        }
    }
}

@Composable
private fun RadioRow(
    label: String,
    isEnabled: Boolean,
    statusText: String? = null
) {
    val displayText = statusText ?: if (isEnabled) "ACTIVE" else "DISABLED"
    val indicatorColor = when {
        statusText != null -> TextMuted
        isEnabled -> SuccessGreen
        else -> WarningAmber
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 11.sp, color = TextSecondary)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(indicatorColor, CircleShape)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = displayText,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = indicatorColor
            )
        }
    }
}
