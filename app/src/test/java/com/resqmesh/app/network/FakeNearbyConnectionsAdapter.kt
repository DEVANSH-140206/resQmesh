package com.resqmesh.app.network

import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.CopyOnWriteArrayList

/**
 * In-memory test double for [NearbyConnectionsClientAdapter] enabling deterministic,
 * multi-peer transport simulations without Google Play Services or real physical radios.
 *
 * ## Transfer Callback Control
 *
 * By default, [sendPayload] fires [PayloadTransferUpdate.Status.SUCCESS] synchronously
 * for each endpoint. This simulates the most common happy-path scenario.
 *
 * Tests that need to verify the distinction between:
 * - SDK task success (send request accepted) vs.
 * - Physical transfer completion ([PayloadTransferUpdate.Status.SUCCESS])
 *
 * should use [pendingTransferPayloadIds] to hold the Task success but delay the transfer
 * callback, then call [simulateTransferSuccess] or [simulateTransferFailure] manually.
 *
 * Tests that need to simulate the Task itself failing (SDK rejects the send request entirely)
 * should set [shouldFailNextSend] = true before calling sendPayload.
 */
class FakeNearbyConnectionsAdapter : NearbyConnectionsClientAdapter {

    var isAdvertising = false
    var isDiscovering = false

    /**
     * If set, startDiscovery will fail with this exception.
     */
    var discoveryFailureException: Exception? = null

    /**
     * If set, startAdvertising will fail with this exception.
     */
    var advertisingFailureException: Exception? = null

    /**
     * Counts the total number of startDiscovery calls.
     */
    var startDiscoveryCallCount = 0

    /**
     * Counts the total number of startAdvertising calls.
     */
    var startAdvertisingCallCount = 0

    /**
     * If true, the next sendPayload call will fail the Task<Void> (SDK rejects the request).
     * This is distinct from a physical transfer failure.
     */
    var shouldFailNextSend = false

    /**
     * If true, sendPayload Tasks succeed but no PayloadTransferUpdate callbacks are fired.
     * Use this to simulate in-flight transfers and manually call simulateTransferSuccess/Failure.
     */
    var holdTransferCallbacks = false

    var currentAdvertisingCallback: ConnectionLifecycleCallback? = null
    var currentDiscoveryCallback: EndpointDiscoveryCallback? = null
    var currentPayloadCallback: PayloadCallback? = null

    // Track sent payloads: (targetEndpointIds, Payload)
    val sentPayloads = CopyOnWriteArrayList<Pair<List<String>, Payload>>()

    // Active peer connections
    val connectedEndpoints = mutableSetOf<String>()

    // Map of payloadId -> (endpointIds, payload) for in-flight transfers
    private val inflightPayloads = mutableMapOf<Long, Pair<List<String>, Payload>>()

    override fun startAdvertising(
        name: String,
        serviceId: String,
        connectionLifecycleCallback: ConnectionLifecycleCallback,
        advertisingOptions: AdvertisingOptions
    ): Task<Void> {
        startAdvertisingCallCount++
        advertisingFailureException?.let {
            return Tasks.forException(it)
        }
        isAdvertising = true
        currentAdvertisingCallback = connectionLifecycleCallback
        return Tasks.forResult(null)
    }

    override fun stopAdvertising() {
        isAdvertising = false
        currentAdvertisingCallback = null
    }

    override fun startDiscovery(
        serviceId: String,
        endpointDiscoveryCallback: EndpointDiscoveryCallback,
        discoveryOptions: DiscoveryOptions
    ): Task<Void> {
        startDiscoveryCallCount++
        discoveryFailureException?.let {
            return Tasks.forException(it)
        }
        isDiscovering = true
        currentDiscoveryCallback = endpointDiscoveryCallback
        return Tasks.forResult(null)
    }

    override fun stopDiscovery() {
        isDiscovering = false
        currentDiscoveryCallback = null
    }

    override fun requestConnection(
        name: String,
        endpointId: String,
        connectionLifecycleCallback: ConnectionLifecycleCallback
    ): Task<Void> {
        currentAdvertisingCallback = connectionLifecycleCallback
        return Tasks.forResult(null)
    }

    override fun acceptConnection(
        endpointId: String,
        payloadCallback: PayloadCallback
    ): Task<Void> {
        currentPayloadCallback = payloadCallback
        connectedEndpoints.add(endpointId)
        return Tasks.forResult(null)
    }

    override fun rejectConnection(endpointId: String): Task<Void> {
        connectedEndpoints.remove(endpointId)
        return Tasks.forResult(null)
    }

    override fun disconnectFromEndpoint(endpointId: String) {
        connectedEndpoints.remove(endpointId)
        currentAdvertisingCallback?.onDisconnected(endpointId)
    }

    override fun stopAllEndpoints() {
        isAdvertising = false
        isDiscovering = false
        connectedEndpoints.clear()
        currentAdvertisingCallback = null
        currentDiscoveryCallback = null
        currentPayloadCallback = null
        inflightPayloads.clear()
    }

    override fun sendPayload(
        endpointId: String,
        payload: Payload
    ): Task<Void> {
        if (shouldFailNextSend) {
            shouldFailNextSend = false
            return Tasks.forException(RuntimeException("Simulated Task sendPayload failure (SDK rejected)"))
        }
        sentPayloads.add(listOf(endpointId) to payload)

        if (holdTransferCallbacks) {
            // Task succeeds but no PayloadTransferUpdate fires yet
            inflightPayloads[payload.id] = listOf(endpointId) to payload
        } else {
            // Default: fire SUCCESS transfer callback synchronously
            currentPayloadCallback?.onPayloadTransferUpdate(
                endpointId,
                PayloadTransferUpdate.Builder()
                    .setPayloadId(payload.id)
                    .setStatus(PayloadTransferUpdate.Status.SUCCESS)
                    .build()
            )
        }
        return Tasks.forResult(null)
    }

    override fun sendPayload(
        endpointIds: List<String>,
        payload: Payload
    ): Task<Void> {
        if (shouldFailNextSend) {
            shouldFailNextSend = false
            return Tasks.forException(RuntimeException("Simulated Task batch sendPayload failure (SDK rejected)"))
        }
        sentPayloads.add(endpointIds to payload)

        if (holdTransferCallbacks) {
            // Task succeeds but no PayloadTransferUpdate fires yet
            inflightPayloads[payload.id] = endpointIds to payload
        } else {
            // Default: fire SUCCESS transfer callback per endpoint synchronously
            for (ep in endpointIds) {
                currentPayloadCallback?.onPayloadTransferUpdate(
                    ep,
                    PayloadTransferUpdate.Builder()
                        .setPayloadId(payload.id)
                        .setStatus(PayloadTransferUpdate.Status.SUCCESS)
                        .build()
                )
            }
        }
        return Tasks.forResult(null)
    }

    // -----------------------------------------------------------------------------------------
    // Test Simulation Triggers
    // -----------------------------------------------------------------------------------------

    fun simulateEndpointFound(endpointId: String, name: String) {
        currentDiscoveryCallback?.onEndpointFound(
            endpointId,
            DiscoveredEndpointInfo("com.resqmesh.app", name)
        )
    }

    fun simulateEndpointLost(endpointId: String) {
        currentDiscoveryCallback?.onEndpointLost(endpointId)
    }

    fun simulateConnectionInitiated(endpointId: String, name: String, isIncoming: Boolean = true) {
        currentAdvertisingCallback?.onConnectionInitiated(
            endpointId,
            ConnectionInfo(name, "1234", isIncoming)
        )
    }

    fun simulateConnectionResultOk(endpointId: String) {
        connectedEndpoints.add(endpointId)
        currentAdvertisingCallback?.onConnectionResult(
            endpointId,
            ConnectionResolution(com.google.android.gms.common.api.Status(ConnectionsStatusCodes.STATUS_OK))
        )
    }

    fun simulateConnectionResultRejected(endpointId: String) {
        connectedEndpoints.remove(endpointId)
        currentAdvertisingCallback?.onConnectionResult(
            endpointId,
            ConnectionResolution(com.google.android.gms.common.api.Status(ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED))
        )
    }

    fun simulateDisconnected(endpointId: String) {
        connectedEndpoints.remove(endpointId)
        currentAdvertisingCallback?.onDisconnected(endpointId)
    }

    fun simulateIncomingPayload(endpointId: String, payload: Payload) {
        currentPayloadCallback?.onPayloadReceived(endpointId, payload)
    }

    /**
     * Fires a [PayloadTransferUpdate.Status.SUCCESS] for a held in-flight payload to a specific endpoint.
     * Only effective when [holdTransferCallbacks] was true during the sendPayload call.
     */
    fun simulateTransferSuccess(payloadId: Long, endpointId: String) {
        currentPayloadCallback?.onPayloadTransferUpdate(
            endpointId,
            PayloadTransferUpdate.Builder()
                .setPayloadId(payloadId)
                .setStatus(PayloadTransferUpdate.Status.SUCCESS)
                .build()
        )
    }

    /**
     * Fires a [PayloadTransferUpdate.Status.FAILURE] for a held in-flight payload to a specific endpoint.
     * Only effective when [holdTransferCallbacks] was true during the sendPayload call.
     */
    fun simulateTransferFailure(payloadId: Long, endpointId: String) {
        currentPayloadCallback?.onPayloadTransferUpdate(
            endpointId,
            PayloadTransferUpdate.Builder()
                .setPayloadId(payloadId)
                .setStatus(PayloadTransferUpdate.Status.FAILURE)
                .build()
        )
    }

    /**
     * Returns the payloadId of the most recently sent payload (via sentPayloads list).
     * Useful for correlating transfer callbacks in tests that use [holdTransferCallbacks].
     */
    fun lastPayloadId(): Long? = sentPayloads.lastOrNull()?.second?.id

    /**
     * Returns all in-flight (held) payload IDs.
     */
    fun inflightPayloadIds(): Set<Long> = inflightPayloads.keys.toSet()
}
