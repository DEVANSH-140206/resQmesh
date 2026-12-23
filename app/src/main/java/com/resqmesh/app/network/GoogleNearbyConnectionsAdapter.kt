package com.resqmesh.app.network

import android.content.Context
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.tasks.Task

/**
 * Concrete [NearbyConnectionsClientAdapter] backed by Google Play Services [ConnectionsClient].
 */
class GoogleNearbyConnectionsAdapter(
    context: Context,
    private val client: ConnectionsClient = Nearby.getConnectionsClient(context.applicationContext)
) : NearbyConnectionsClientAdapter {

    override fun startAdvertising(
        name: String,
        serviceId: String,
        connectionLifecycleCallback: ConnectionLifecycleCallback,
        advertisingOptions: AdvertisingOptions
    ): Task<Void> {
        return client.startAdvertising(name, serviceId, connectionLifecycleCallback, advertisingOptions)
    }

    override fun stopAdvertising() {
        client.stopAdvertising()
    }

    override fun startDiscovery(
        serviceId: String,
        endpointDiscoveryCallback: EndpointDiscoveryCallback,
        discoveryOptions: DiscoveryOptions
    ): Task<Void> {
        return client.startDiscovery(serviceId, endpointDiscoveryCallback, discoveryOptions)
    }

    override fun stopDiscovery() {
        client.stopDiscovery()
    }

    override fun requestConnection(
        name: String,
        endpointId: String,
        connectionLifecycleCallback: ConnectionLifecycleCallback
    ): Task<Void> {
        return client.requestConnection(name, endpointId, connectionLifecycleCallback)
    }

    override fun acceptConnection(
        endpointId: String,
        payloadCallback: PayloadCallback
    ): Task<Void> {
        return client.acceptConnection(endpointId, payloadCallback)
    }

    override fun rejectConnection(endpointId: String): Task<Void> {
        return client.rejectConnection(endpointId)
    }

    override fun disconnectFromEndpoint(endpointId: String) {
        client.disconnectFromEndpoint(endpointId)
    }

    override fun stopAllEndpoints() {
        client.stopAllEndpoints()
    }

    override fun sendPayload(
        endpointId: String,
        payload: Payload
    ): Task<Void> {
        return client.sendPayload(endpointId, payload)
    }

    override fun sendPayload(
        endpointIds: List<String>,
        payload: Payload
    ): Task<Void> {
        return client.sendPayload(endpointIds, payload)
    }
}
