package com.resqmesh.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.resqmesh.app.data.local.hop.MessageHopRepository
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.gateway.service.GatewayUploadManager
import com.resqmesh.app.network.MeshForegroundService
import com.resqmesh.app.network.MeshMessageRelay
import com.resqmesh.app.network.NearbyMeshTransport
import com.resqmesh.app.network.NearbyPermissionManager
import com.resqmesh.app.ui.components.ResQMeshBottomNav
import com.resqmesh.app.ui.components.ResQMeshTopBar
import com.resqmesh.app.ui.navigation.ResQMeshNavDestination
import com.resqmesh.app.ui.navigation.ResQMeshTab
import com.resqmesh.app.ui.screens.AlertDetailScreen
import com.resqmesh.app.ui.screens.AlertsScreen
import com.resqmesh.app.ui.screens.CreateSosScreen
import com.resqmesh.app.ui.screens.GatewayScreen
import com.resqmesh.app.ui.screens.MeshJourneyScreen
import com.resqmesh.app.ui.screens.NearbyDevicesScreen
import com.resqmesh.app.ui.screens.SettingsScreen
import com.resqmesh.app.ui.screens.SosHomeScreen
import com.resqmesh.app.ui.theme.CoalBlack
import kotlinx.coroutines.launch

/**
 * Top-level Crimson & Coal application container for ResQMesh.
 *
 * Normal user experience exposes strictly 3 primary destinations:
 * 1. SOS Home
 * 2. Nearby Devices
 * 3. Mesh Journey
 *
 * Automatically opens Mesh Journey when an SOS is sent or received over the mesh.
 */
@Composable
fun ResQMeshApp(
    relay: MeshMessageRelay,
    gatewayManager: GatewayUploadManager?,
    hopRepository: MessageHopRepository? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transport = relay.transport as? NearbyMeshTransport
    val allRecords by relay.repository.observeRecords().collectAsState(initial = emptyList())

    val criticalAlertCount = remember(allRecords) {
        allRecords.count { it.message.priority == EmergencyPriority.CRITICAL }
    }

    val isOnline = gatewayManager?.connectivityObserver?.isOnline() ?: false

    var backStack by remember {
        mutableStateOf(listOf<ResQMeshNavDestination>(ResQMeshNavDestination.Home))
    }

    val currentDestination = backStack.lastOrNull() ?: ResQMeshNavDestination.Home
    val canGoBack = backStack.size > 1

    fun popBack(): Boolean {
        if (backStack.size > 1) {
            backStack = backStack.dropLast(1)
            return true
        }
        return false
    }

    fun navigateTo(destination: ResQMeshNavDestination) {
        if (destination == currentDestination) return
        backStack = backStack + destination
    }

    fun selectTab(tab: ResQMeshTab) {
        val dest = when (tab) {
            ResQMeshTab.HOME -> ResQMeshNavDestination.Home
            ResQMeshTab.NEARBY -> ResQMeshNavDestination.Nearby
            ResQMeshTab.JOURNEY -> ResQMeshNavDestination.MeshJourney(
                (currentDestination as? ResQMeshNavDestination.MeshJourney)?.messageId
            )
        }

        backStack = if (dest is ResQMeshNavDestination.Home) {
            listOf(ResQMeshNavDestination.Home)
        } else {
            listOf(ResQMeshNavDestination.Home, dest)
        }
    }

    // Automatically open Mesh Journey with the received SOS selected and notify
    DisposableEffect(relay) {
        relay.onSosMessageReceivedListener = { receivedMessageId ->
            scope.launch {
                val record = relay.repository.getRecordById(receivedMessageId)
                if (record != null) {
                    com.resqmesh.app.network.EmergencyAlertNotifier.notifyIncomingSos(
                        context,
                        record.message
                    )
                }
                backStack = listOf(
                    ResQMeshNavDestination.Home,
                    ResQMeshNavDestination.MeshJourney(receivedMessageId)
                )
            }
        }
        onDispose {
            relay.onSosMessageReceivedListener = null
        }
    }

    // Automatically start foreground mesh service + Nearby radio sessions if permissions are granted
    LaunchedEffect(Unit) {
        if (NearbyPermissionManager.hasAllPermissions(context)) {
            MeshForegroundService.startIfPermitted(context)
            transport?.connectionManager?.let { mgr ->
                launch { mgr.startAdvertising() }
                launch { mgr.startDiscovery() }
            }
        }
    }

    BackHandler(enabled = canGoBack) {
        popBack()
    }

    val currentTab = when (currentDestination) {
        is ResQMeshNavDestination.Home, is ResQMeshNavDestination.CreateSos -> ResQMeshTab.HOME
        is ResQMeshNavDestination.Nearby, is ResQMeshNavDestination.Settings -> ResQMeshTab.NEARBY
        is ResQMeshNavDestination.MeshJourney,
        is ResQMeshNavDestination.Alerts,
        is ResQMeshNavDestination.AlertDetail,
        is ResQMeshNavDestination.Gateway -> ResQMeshTab.JOURNEY
    }

    // Show TopAppBar only for hidden/developer sub-screens; primary 3 screens match Crimson & Coal full-bleed design
    val showDeveloperTopBar = currentDestination is ResQMeshNavDestination.Settings ||
        currentDestination is ResQMeshNavDestination.Alerts ||
        currentDestination is ResQMeshNavDestination.AlertDetail ||
        currentDestination is ResQMeshNavDestination.Gateway ||
        currentDestination is ResQMeshNavDestination.CreateSos

    Scaffold(
        topBar = {
            if (showDeveloperTopBar) {
                val (title, subtitle) = when (currentDestination) {
                    is ResQMeshNavDestination.Settings -> "DEVELOPER DIAGNOSTICS" to "MANUAL RADIO & PERMISSIONS"
                    is ResQMeshNavDestination.Alerts -> "STORED ALERTS" to "ROOM DATABASE LOG"
                    is ResQMeshNavDestination.AlertDetail -> "ALERT DETAILS" to "INCIDENT TELEMETRY"
                    is ResQMeshNavDestination.Gateway -> "GATEWAY UPLINK" to "SUPABASE CLOUD SYNC"
                    else -> "RESQMESH" to "EMERGENCY MESH"
                }
                ResQMeshTopBar(
                    title = title,
                    subtitle = subtitle,
                    isOnline = isOnline,
                    onBack = if (canGoBack) { { popBack() } } else null
                )
            }
        },
        bottomBar = {
            ResQMeshBottomNav(
                selectedTab = currentTab,
                onSelectTab = { selectTab(it) },
                alertBadgeCount = criticalAlertCount
            )
        },
        containerColor = CoalBlack,
        modifier = modifier
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(CoalBlack)
        ) {
            when (currentDestination) {
                is ResQMeshNavDestination.Home -> {
                    SosHomeScreen(
                        relay = relay,
                        onSosBroadcastSuccess = { messageId ->
                            backStack = listOf(
                                ResQMeshNavDestination.Home,
                                ResQMeshNavDestination.MeshJourney(messageId)
                            )
                        }
                    )
                }

                is ResQMeshNavDestination.Nearby -> {
                    val app = context.applicationContext as? com.resqmesh.app.ResQMeshApplication
                    NearbyDevicesScreen(
                        transport = transport,
                        locationManager = app?.peerLocationManager,
                        onOpenDeveloperSettings = { navigateTo(ResQMeshNavDestination.Settings) }
                    )
                }

                is ResQMeshNavDestination.MeshJourney -> {
                    MeshJourneyScreen(
                        selectedMessageId = currentDestination.messageId,
                        repository = relay.repository,
                        hopRepository = hopRepository ?: relay.hopRepository,
                        gatewayManager = gatewayManager,
                        onSelectMessage = { msgId ->
                            backStack = listOf(
                                ResQMeshNavDestination.Home,
                                ResQMeshNavDestination.MeshJourney(msgId)
                            )
                        }
                    )
                }

                is ResQMeshNavDestination.CreateSos -> {
                    CreateSosScreen(
                        relay = relay,
                        onSosBroadcastSuccess = { messageId ->
                            backStack = listOf(
                                ResQMeshNavDestination.Home,
                                ResQMeshNavDestination.MeshJourney(messageId)
                            )
                        },
                        onCancel = { popBack() }
                    )
                }

                is ResQMeshNavDestination.Alerts -> {
                    AlertsScreen(
                        repository = relay.repository,
                        onAlertClick = { messageId ->
                            navigateTo(ResQMeshNavDestination.AlertDetail(messageId))
                        }
                    )
                }

                is ResQMeshNavDestination.AlertDetail -> {
                    AlertDetailScreen(
                        messageId = currentDestination.messageId,
                        repository = relay.repository,
                        onBack = { popBack() }
                    )
                }

                is ResQMeshNavDestination.Gateway -> {
                    GatewayScreen(
                        gatewayManager = gatewayManager
                    )
                }

                is ResQMeshNavDestination.Settings -> {
                    SettingsScreen(
                        transport = transport,
                        gatewayManager = gatewayManager
                    )
                }
            }
        }
    }
}
