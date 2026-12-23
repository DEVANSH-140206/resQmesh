package com.resqmesh.app

import android.app.Application
import android.os.Build
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.hop.MeshHopDatabase
import com.resqmesh.app.data.local.hop.RoomMessageHopRepository
import com.resqmesh.app.data.local.repository.RoomEmergencyMessageRepository
import com.resqmesh.app.gateway.auth.AndroidKeystoreGatewayTokenStorage
import com.resqmesh.app.gateway.auth.GatewayTokenManager
import com.resqmesh.app.gateway.auth.HttpUrlConnectionSupabaseAuthClient
import com.resqmesh.app.gateway.auth.SupabaseAuthClient
import com.resqmesh.app.gateway.auth.UnavailableGatewayTokenStorage
import com.resqmesh.app.gateway.config.GatewayConfig
import com.resqmesh.app.gateway.data.GatewayDatabase
import com.resqmesh.app.gateway.network.AndroidNetworkConnectivityObserver
import com.resqmesh.app.gateway.network.HttpUrlConnectionGatewayClient
import com.resqmesh.app.gateway.repository.RoomGatewayOutboxRepository
import com.resqmesh.app.gateway.repository.SharedPrefsGatewayRoleRepository
import com.resqmesh.app.gateway.service.AndroidGatewayWorkScheduler
import com.resqmesh.app.gateway.service.GatewayUploadManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Application-scoped container managing the lifecycle of persistent databases,
 * repositories, and the background gateway uplink subsystem.
 *
 * ## Lifecycle Decoupling:
 * Databases and background workers are owned by [Application], NOT [android.app.Activity].
 * - Screen rotation and Activity destruction do NOT close or invalidate databases.
 * - Background WorkManager workers access open, valid database instances safely.
 * - Databases remain open for the entire process lifetime.
 */
class ResQMeshApplication : Application() {

    lateinit var database: ResQMeshDatabase
        private set

    lateinit var gatewayDatabase: GatewayDatabase
        private set

    lateinit var hopDatabase: MeshHopDatabase
        private set

    lateinit var emergencyRepository: RoomEmergencyMessageRepository
        private set

    lateinit var hopRepository: RoomMessageHopRepository
        private set

    lateinit var gatewayOutboxRepository: RoomGatewayOutboxRepository
        private set

    lateinit var gatewayRoleRepository: SharedPrefsGatewayRoleRepository
        private set

    lateinit var connectivityObserver: AndroidNetworkConnectivityObserver
        private set

    lateinit var gatewayHttpClient: HttpUrlConnectionGatewayClient
        private set

    lateinit var supabaseAuthClient: SupabaseAuthClient
        private set

    lateinit var gatewayTokenManager: GatewayTokenManager
        private set

    lateinit var workScheduler: AndroidGatewayWorkScheduler
        private set

    lateinit var gatewayUploadManager: GatewayUploadManager
        private set

    lateinit var peerLocationManager: com.resqmesh.app.network.PeerLocationManager
        private set

    val engine: com.resqmesh.app.domain.engine.EmergencyMessageEngine by lazy {
        com.resqmesh.app.domain.engine.EmergencyMessageEngine(repository = emergencyRepository)
    }

    val connectionManager: com.resqmesh.app.network.NearbyConnectionManager by lazy {
        val endpointName = com.resqmesh.app.network.NearbyNodeIdManager.getOrCreateEndpointName(this)
        com.resqmesh.app.network.NearbyConnectionManager(
            adapter = com.resqmesh.app.network.GoogleNearbyConnectionsAdapter(this),
            localEndpointName = endpointName
        )
    }

    val bluetoothTransport: com.resqmesh.app.network.BluetoothRfcommMeshTransport by lazy {
        val endpointName = com.resqmesh.app.network.NearbyNodeIdManager.getOrCreateEndpointName(this)
        com.resqmesh.app.network.BluetoothRfcommMeshTransport(
            context = this,
            localNodeId = endpointName
        )
    }

    val transport: com.resqmesh.app.network.NearbyMeshTransport by lazy {
        com.resqmesh.app.network.CompositeMeshTransport(
            connectionManager = connectionManager,
            bluetoothTransport = bluetoothTransport
        )
    }

    val relay: com.resqmesh.app.network.MeshMessageRelay by lazy {
        com.resqmesh.app.network.MeshMessageRelay(
            transport = transport,
            engine = engine,
            repository = emergencyRepository,
            gatewayUploadManager = gatewayUploadManager,
            hopRepository = hopRepository
        )
    }

    override fun onCreate() {
        super.onCreate()

        // 1. Initialize persistent Room databases
        database = ResQMeshDatabase.buildDatabase(this)
        gatewayDatabase = GatewayDatabase.buildDatabase(this)
        hopDatabase = MeshHopDatabase.buildDatabase(this)

        // 2. Initialize repositories and clients
        emergencyRepository = RoomEmergencyMessageRepository(database.emergencyMessageDao())
        hopRepository = RoomMessageHopRepository(hopDatabase.messageHopDao())
        gatewayOutboxRepository = RoomGatewayOutboxRepository(gatewayDatabase.gatewayOutboxDao())
        gatewayRoleRepository = SharedPrefsGatewayRoleRepository(this)
        connectivityObserver = AndroidNetworkConnectivityObserver(this)
        gatewayHttpClient = HttpUrlConnectionGatewayClient()
        workScheduler = AndroidGatewayWorkScheduler(this)

        supabaseAuthClient = HttpUrlConnectionSupabaseAuthClient()
        val tokenStorage = try {
            AndroidKeystoreGatewayTokenStorage(this)
        } catch (e: Throwable) {
            UnavailableGatewayTokenStorage(e.message ?: "Keystore initialization failed")
        }
        gatewayTokenManager = GatewayTokenManager(
            authClient = supabaseAuthClient,
            storage = tokenStorage
        )

        // Generate persistent local gateway identifier
        val shortId = UUID.randomUUID().toString().take(4)
        val model = Build.MODEL.take(8).replace(" ", "")
        val localGatewayId = "ResQ-$model-$shortId"

        val config = GatewayConfig.fromBuildConfig(gatewayId = localGatewayId)

        // 3. Initialize GatewayUploadManager with WorkScheduler and GatewayTokenManager
        gatewayUploadManager = GatewayUploadManager(
            outboxRepository = gatewayOutboxRepository,
            emergencyRepository = emergencyRepository,
            httpClient = gatewayHttpClient,
            connectivityObserver = connectivityObserver,
            roleRepository = gatewayRoleRepository,
            config = config,
            workScheduler = workScheduler,
            tokenProvider = gatewayTokenManager,
            hopRepository = hopRepository
        )

        // 4. Start background connectivity monitoring and startup recovery
        gatewayUploadManager.start()

        // 5. Initialize peer location manager
        peerLocationManager = com.resqmesh.app.network.PeerLocationManager(this)

        // Wire Bluetooth RFCOMM location and disconnect events
        bluetoothTransport.locationUpdateReceiver = { locUpdate ->
            peerLocationManager.updatePeerLocation(locUpdate, isOnline = true)
        }
        bluetoothTransport.peerDisconnectedListener = { address ->
            peerLocationManager.setPeerOnlineStatus(address, isOnline = false)
        }

        // Wire incoming SOS listener for haptic vibration and notification alert
        relay.onSosMessageReceivedListener = { messageId ->
            CoroutineScope(Dispatchers.IO).launch {
                val record = emergencyRepository.getRecordById(messageId)
                if (record != null) {
                    com.resqmesh.app.network.EmergencyAlertNotifier.notifyIncomingSos(
                        this@ResQMeshApplication,
                        record.message
                    )
                }
            }
        }

        // 6. If gateway mode is enabled, schedule durable WorkManager upload job
        if (gatewayRoleRepository.isGatewayEnabled()) {
            workScheduler.scheduleDurableUpload()
        }
    }
}
