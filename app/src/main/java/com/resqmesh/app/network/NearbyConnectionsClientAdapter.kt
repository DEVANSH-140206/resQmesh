package com.resqmesh.app.network

import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.tasks.Task

/**
 * Adapter interface abstracting Google Nearby [com.google.android.gms.nearby.connection.ConnectionsClient].
 * Allows comprehensive unit testing with test doubles without invoking proprietary Google Play Services APIs.
 */
interface NearbyConnectionsClientAdapter {

    fun startAdvertising(
        name: String,
        serviceId: String,
        connectionLifecycleCallback: ConnectionLifecycleCallback,
        advertisingOptions: AdvertisingOptions
    ): Task<Void>

    fun stopAdvertising()

    fun startDiscovery(
        serviceId: String,
        endpointDiscoveryCallback: EndpointDiscoveryCallback,
        discoveryOptions: DiscoveryOptions
    ): Task<Void>

    fun stopDiscovery()

    fun requestConnection(
        name: String,
        endpointId: String,
        connectionLifecycleCallback: ConnectionLifecycleCallback
    ): Task<Void>

    fun acceptConnection(
        endpointId: String,
        payloadCallback: PayloadCallback
    ): Task<Void>

    fun rejectConnection(
        endpointId: String
    ): Task<Void>

    fun disconnectFromEndpoint(endpointId: String)

    fun stopAllEndpoints()

    fun sendPayload(
        endpointId: String,
        payload: Payload
    ): Task<Void>

    fun sendPayload(
        endpointIds: List<String>,
        payload: Payload
    ): Task<Void>
}
