package com.resqmesh.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.resqmesh.app.network.MeshForegroundService
import com.resqmesh.app.network.NearbyConnectionState
import com.resqmesh.app.network.NearbyEndpoint
import com.resqmesh.app.network.NearbyMeshTransport
import com.resqmesh.app.network.NearbyPermissionManager
import com.resqmesh.app.network.NearbyRadioManager
import com.resqmesh.app.ui.components.DarkTacticalMapBackdrop
import com.resqmesh.app.ui.theme.CoalBorder
import com.resqmesh.app.ui.theme.CoalDark
import com.resqmesh.app.ui.theme.CoalElevated
import com.resqmesh.app.ui.theme.CrimsonBright
import com.resqmesh.app.ui.theme.CrimsonDark
import com.resqmesh.app.ui.theme.CrimsonPrimary
import com.resqmesh.app.ui.theme.SuccessGreen
import com.resqmesh.app.ui.theme.TextMuted
import com.resqmesh.app.ui.theme.TextPrimary
import com.resqmesh.app.ui.theme.TextSecondary
import com.resqmesh.app.ui.theme.WarningAmber
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Screen 2 — Nearby Devices (Crimson & Coal Style 1 Reference).
 *
 * - Dark street map with subtle red terrain accents & attribution.
 * - Floating top header: NEARBY DEVICES + dynamic real count ("X Devices within range").
 * - Center prominent red beacon marker ("MY DEVICE") with concentric animated red scanning ripples.
 * - Real discovered/connected peer markers ONLY (never hardcoded).
 * - Bottom searching/mesh status panel with pulsing crimson radar icon.
 * - Automatic advertising + discovery once permissions are granted (manual radio controls
 *   kept discreetly accessible by long-pressing the header for developer diagnostics).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NearbyDevicesScreen(
    transport: NearbyMeshTransport?,
    locationManager: com.resqmesh.app.network.PeerLocationManager? = null,
    onOpenDeveloperSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Compass sensor helper
    val compassHelper = remember { com.resqmesh.app.ui.util.CompassSensorHelper(context) }
    val compassHeading by compassHelper.headingFlow.collectAsState()
    DisposableEffect(Unit) {
        compassHelper.start()
        onDispose { compassHelper.stop() }
    }

    // Local device coordinates
    var myCoordinates by remember { mutableStateOf(com.resqmesh.app.ui.util.DeviceLocationHelper.getLastKnownCoordinates(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            myCoordinates = com.resqmesh.app.ui.util.DeviceLocationHelper.getLastKnownCoordinates(context)
            locationManager?.updateRelativeDistances(myCoordinates?.latitude, myCoordinates?.longitude)
            kotlinx.coroutines.delay(5000L)
        }
    }

    val peerLocations by (locationManager?.peerLocations ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap())).collectAsState()

    val connectionState by transport?.connectionState?.collectAsState()
        ?: remember { mutableStateOf(NearbyConnectionState()) }

    var permissionsGranted by remember { mutableStateOf(NearbyPermissionManager.hasAllPermissions(context)) }
    var radioStatus by remember { mutableStateOf(NearbyRadioManager.checkRadioStatus(context)) }
    var showSettingsRationaleDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        permissionsGranted = results.values.all { it }
        radioStatus = NearbyRadioManager.checkRadioStatus(context)
        if (permissionsGranted) {
            MeshForegroundService.startIfPermitted(context)
            scope.launch {
                transport?.connectionManager?.startAdvertising()
                transport?.connectionManager?.startDiscovery()
            }
        } else {
            val activity = context as? android.app.Activity
            val permanentlyDenied = activity != null && results.keys.any {
                NearbyPermissionManager.isPermanentlyDenied(activity, it)
            }
            if (permanentlyDenied) {
                showSettingsRationaleDialog = true
            }
        }
    }

    // Automatically request permissions & start mesh scanning on screen display
    LaunchedEffect(Unit) {
        permissionsGranted = NearbyPermissionManager.hasAllPermissions(context)
        radioStatus = NearbyRadioManager.checkRadioStatus(context)
        if (permissionsGranted) {
            MeshForegroundService.startIfPermitted(context)
            transport?.connectionManager?.let { mgr ->
                launch { mgr.startAdvertising() }
                launch { mgr.startDiscovery() }
            }
        } else {
            val missing = NearbyPermissionManager.getMissingPermissions(context)
            if (missing.isNotEmpty()) {
                permissionLauncher.launch(missing.toTypedArray())
            }
        }
    }

    // Refresh permissions and radio status when returning from Settings or background
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionsGranted = NearbyPermissionManager.hasAllPermissions(context)
                radioStatus = NearbyRadioManager.checkRadioStatus(context)
                if (permissionsGranted) {
                    MeshForegroundService.startIfPermitted(context)
                    transport?.connectionManager?.let { mgr ->
                        scope.launch { mgr.startAdvertising() }
                        scope.launch { mgr.startDiscovery() }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    if (showSettingsRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsRationaleDialog = false },
            title = {
                Text("Nearby Permissions Required", fontWeight = FontWeight.Bold, color = TextPrimary)
            },
            text = {
                Text(
                    "Bluetooth and Nearby Wi-Fi permissions are required to automatically discover and relay emergency SOS beacons offline. Please enable them in App Settings.",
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
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showSettingsRationaleDialog = false }) {
                    Text("Cancel", color = TextMuted)
                }
            },
            containerColor = CoalDark,
            shape = RoundedCornerShape(14.dp)
        )
    }

    // Combine real connected and discovered peers, strictly deduplicated by canonical node name/ID
    val activePeers: List<NearbyEndpoint> = remember(
        connectionState.connectedEndpoints,
        connectionState.discoveredEndpoints
    ) {
        val merged = LinkedHashMap<String, NearbyEndpoint>()
        // 1. Add connected endpoints (keyed by canonical name if available, else id)
        connectionState.connectedEndpoints.forEach { (id, ep) ->
            val key = ep.name.takeIf { it.isNotBlank() && it.startsWith("ResQ-") } ?: id
            merged[key] = ep
        }
        // 2. Add discovered endpoints only if not already present
        connectionState.discoveredEndpoints.forEach { (id, ep) ->
            val key = ep.name.takeIf { it.isNotBlank() && it.startsWith("ResQ-") } ?: id
            if (!merged.containsKey(key)) {
                merged[key] = ep
            }
        }
        merged.values.toList()
    }

    val isScanning = connectionState.isDiscovering || connectionState.isAdvertising

    // Independent ~2-second radar ripple animation (cycle = 2000ms)
    // Continuous and decoupled from radio/advertising/discovery invocations.
    val infiniteTransition = rememberInfiniteTransition(label = "NearbyScanRipples")
    val ripple1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "Ripple1"
    )
    val ripple2 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, delayMillis = 666, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "Ripple2"
    )
    val ripple3 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, delayMillis = 1333, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "Ripple3"
    )

    // At each completed ripple cycle, refresh displayed radar snapshot/count
    var radarCycleTick by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(2000L)
            radarCycleTick = System.currentTimeMillis()
        }
    }

    // Radar snapshot/count updates at every completed ripple cycle or immediately on peer changes
    val displayedPeerCount = remember(radarCycleTick, activePeers.size) {
        activePeers.size
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Dark Street Map + Concentric Scanning Ripples
        DarkTacticalMapBackdrop(
            attributionText = "Offline Mesh Radar • No External Map API",
            overlayContent = {
                val center = Offset(size.width * 0.5f, size.height * 0.49f)
                val maxRadius = size.minDimension * 0.44f

                if (isScanning || permissionsGranted) {
                    listOf(ripple1, ripple2, ripple3).forEach { progress ->
                        val radius = 26f + (maxRadius * progress)
                        val alpha = (1f - progress).coerceIn(0f, 1f) * 0.45f
                        drawCircle(
                            color = CrimsonPrimary.copy(alpha = alpha),
                            radius = radius,
                            center = center,
                            style = Stroke(width = 2.5f)
                        )
                    }
                }
            }
        )

        // 2. Real Discovered / Connected & Cached Geographic Peer Markers
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val centerX = constraints.maxWidth * 0.5f
            val centerY = constraints.maxHeight * 0.49f
            val baseOrbitRadius = constraints.maxWidth * 0.28f

            activePeers.forEachIndexed { index, peer ->
                val peerLoc = peerLocations[peer.name] ?: peerLocations[peer.id]

                // Determine bearing: use real compass heading + GPS bearing if available, else schematic orbit
                val effectiveAngleDeg = if (peerLoc?.bearingDegrees != null) {
                    // Geographic relative angle adjusted by phone compass heading
                    (peerLoc.bearingDegrees - compassHeading)
                } else {
                    ((index * (360.0 / activePeers.size.coerceAtLeast(1))) - 90.0).toFloat()
                }

                val angleRad = (effectiveAngleDeg - 90.0) * (PI / 180.0)
                val distanceScale = if (peerLoc?.distanceMeters != null) {
                    // Scale distance: 0m -> 0.18f, 100m+ -> 0.38f
                    (0.18f + (peerLoc.distanceMeters / 500f).coerceIn(0f, 0.20f)) * constraints.maxWidth
                } else {
                    baseOrbitRadius
                }

                val px = centerX + (distanceScale * cos(angleRad)).toFloat()
                val py = centerY + (distanceScale * 1.12f * sin(angleRad)).toFloat()

                val isConnected = connectionState.connectedEndpoints.containsKey(peer.id)
                val statusLabel = when {
                    isConnected -> "CONNECTED"
                    peerLoc?.isStale == true -> "OFFLINE • ${peerLoc.formatAge()}"
                    peer.status == com.resqmesh.app.network.EndpointConnectionStatus.CONNECTED -> "CONNECTED"
                    peer.status == com.resqmesh.app.network.EndpointConnectionStatus.CONNECTING -> "CONNECTING"
                    peer.status == com.resqmesh.app.network.EndpointConnectionStatus.DISCOVERED -> "DETECTED"
                    peer.status == com.resqmesh.app.network.EndpointConnectionStatus.DISCONNECTED -> "DISCONNECTED"
                    else -> "OFFLINE"
                }

                val distanceSubtitle = peerLoc?.distanceMeters?.let { meters ->
                    if (meters < 1000) "~${meters.roundToInt()}m" else String.format(java.util.Locale.US, "%.1fkm", meters / 1000f)
                }

                PeerMapMarker(
                    peerName = peer.name,
                    statusLabel = statusLabel,
                    distanceLabel = distanceSubtitle,
                    isConnected = isConnected,
                    isStale = peerLoc?.isStale ?: (!isConnected),
                    modifier = Modifier.offset {
                        IntOffset((px - 70).roundToInt(), (py - 28).roundToInt())
                    }
                )
            }

            // 3. Center Local Device Marker ("MY DEVICE" + glowing red emergency beacon)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = (-10).dp)
            ) {
                Box(
                    modifier = Modifier
                        .shadow(8.dp, RoundedCornerShape(10.dp))
                        .clip(RoundedCornerShape(10.dp))
                        .background(CoalDark)
                        .border(1.dp, CoalBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "MY DEVICE",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.8.sp,
                        color = TextPrimary
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Glowing red emergency beacon marker
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    CrimsonBright.copy(alpha = 0.55f),
                                    CrimsonPrimary.copy(alpha = 0.20f),
                                    Color.Transparent
                                )
                            )
                        )
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .shadow(12.dp, CircleShape, spotColor = CrimsonBright)
                            .clip(CircleShape)
                            .background(Color(0xFFDFDFE6))
                            .border(2.dp, Color.White, CircleShape)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(CrimsonBright, CrimsonPrimary, CrimsonDark)
                                    )
                                )
                        )
                    }
                }
            }
        }

        // 4. Floating Top Header Card (Match Reference)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp)
                .align(Alignment.TopCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(12.dp, RoundedCornerShape(16.dp))
                    .clip(RoundedCornerShape(16.dp))
                    .background(CoalDark.copy(alpha = 0.94f))
                    .border(1.dp, CoalBorder, RoundedCornerShape(16.dp))
                    .combinedClickable(
                        onClick = {},
                        onLongClick = { onOpenDeveloperSettings() }
                    )
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Text(
                    text = "NEARBY DEVICES",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                val peerCount = displayedPeerCount
                val deviceWord = if (peerCount == 1) "Device" else "Devices"
                Text(
                    text = "$peerCount $deviceWord within range",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
        }

        // 5. Bottom Floating Searching / Mesh Status Panel (Match Reference)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp)
                .align(Alignment.BottomCenter)
        ) {
            val statusMessage = when {
                !permissionsGranted -> "Nearby permissions required — Tap to grant"
                !radioStatus.isReady -> radioStatus.blockers.firstOrNull() ?: "Enable Bluetooth to scan mesh"
                connectionState.connectedEndpoints.isNotEmpty() ->
                    "Mesh active • ${connectionState.connectedEndpoints.size} peer(s) linked"
                isScanning -> "Searching mesh..."
                else -> "Starting mesh radar..."
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(14.dp, RoundedCornerShape(22.dp))
                    .clip(RoundedCornerShape(22.dp))
                    .background(CoalDark.copy(alpha = 0.95f))
                    .border(
                        1.dp,
                        if (!permissionsGranted || !radioStatus.isReady) WarningAmber.copy(alpha = 0.5f) else CoalBorder,
                        RoundedCornerShape(22.dp)
                    )
                    .clickable {
                        if (!permissionsGranted) {
                            val missing = NearbyPermissionManager.getMissingPermissions(context)
                            if (missing.isNotEmpty()) {
                                permissionLauncher.launch(missing.toTypedArray())
                            }
                        } else if (radioStatus.isBluetoothPermissionDenied) {
                            val missing = NearbyPermissionManager.getMissingPermissions(context)
                            if (missing.isNotEmpty()) {
                                permissionLauncher.launch(missing.toTypedArray())
                            } else {
                                context.startActivity(NearbyRadioManager.createAppSettingsIntent(context.packageName))
                            }
                        } else if (!radioStatus.isBluetoothEnabled) {
                            context.startActivity(NearbyRadioManager.createEnableBluetoothIntent())
                        } else {
                            scope.launch {
                                transport?.connectionManager?.startAdvertising()
                                transport?.connectionManager?.startDiscovery()
                            }
                        }
                    }
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = statusMessage,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (!permissionsGranted || !radioStatus.isReady) WarningAmber else TextSecondary
                    )
                    if (connectionState.lastErrorMessage != null && permissionsGranted && radioStatus.isReady) {
                        Text(
                            text = connectionState.lastErrorMessage ?: "",
                            fontSize = 10.sp,
                            color = TextMuted,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Crimson Radar Semicircle Icon (matching bottom-right of reference panel)
                Canvas(modifier = Modifier.size(30.dp)) {
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.85f
                    drawCircle(
                        color = CrimsonBright,
                        radius = 3.5f,
                        center = Offset(cx, cy)
                    )
                    val radii = listOf(size.width * 0.28f, size.width * 0.45f, size.width * 0.62f)
                    radii.forEachIndexed { idx, r ->
                        val arcPath = Path().apply {
                            moveTo(cx - r * 0.72f, cy - r * 0.7f)
                            quadraticTo(cx, cy - r * 1.15f, cx + r * 0.72f, cy - r * 0.7f)
                        }
                        drawPath(
                            path = arcPath,
                            color = CrimsonPrimary.copy(alpha = 0.9f - idx * 0.22f),
                            style = Stroke(width = 2.4f, cap = StrokeCap.Round)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PeerMapMarker(
    peerName: String,
    statusLabel: String,
    distanceLabel: String? = null,
    isConnected: Boolean,
    isStale: Boolean = false,
    modifier: Modifier = Modifier
) {
    // Blinking animation for stale / offline cached peers
    val infiniteTransition = rememberInfiniteTransition(label = "PeerMarkerBlink")
    val alphaAnim by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isStale) 0.35f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "AlphaAnim"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(140.dp)
            .alpha(if (isStale) alphaAnim else 1f)
    ) {
        Box(
            modifier = Modifier
                .shadow(6.dp, RoundedCornerShape(8.dp))
                .clip(RoundedCornerShape(8.dp))
                .background(CoalElevated.copy(alpha = 0.95f))
                .border(
                    1.dp,
                    if (isConnected) CrimsonPrimary.copy(alpha = 0.8f) else if (isStale) WarningAmber.copy(alpha = 0.5f) else CoalBorder,
                    RoundedCornerShape(8.dp)
                )
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = peerName.take(16),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1
                )
                Text(
                    text = if (!distanceLabel.isNullOrBlank()) "$statusLabel • $distanceLabel" else statusLabel,
                    fontSize = 8.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (isConnected) SuccessGreen else if (isStale) WarningAmber else TextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Box(
            modifier = Modifier
                .size(14.dp)
                .shadow(8.dp, CircleShape, spotColor = if (isConnected) CrimsonBright else WarningAmber)
                .clip(CircleShape)
                .background(if (isConnected) CrimsonBright else if (isStale) WarningAmber else CrimsonPrimary)
                .border(2.dp, if (isConnected) Color(0xFFFFB3B6) else Color(0xFFFFE0B2), CircleShape)
        )
    }
}
