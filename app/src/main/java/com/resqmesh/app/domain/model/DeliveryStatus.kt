package com.resqmesh.app.domain.model

/**
 * Tracks the local transmission and relay lifecycle of an emergency message.
 *
 * Distinct lifecycle states:
 * - [PENDING_SEND] / [PENDING_FORWARD]: Stored durably in Room, awaiting mesh transmission.
 * - [SENDING]: Outbound transmission request accepted by the local transport layer.
 * - [TRANSFERRED_TO_PEER]: Raw bytes transferred across the physical wireless link to immediate neighbor peer(s).
 *   (Confirms local link transfer only; does NOT imply remote application receipt or multi-hop delivery).
 * - [ACK_RECEIVED]: Application-level acknowledgement explicitly received from a destination peer.
 * - [SENT]: Legacy alias for initial outbound transmission completion.
 * - [FORWARDED]: Mesh store-and-forward relay completed to immediate peer(s).
 * - [RETRY_PENDING]: Transmission failed; awaiting exponential backoff window.
 * - [FAILED]: Transmission retry attempts exhausted.
 * - [EXPIRED]: Message TTL has elapsed; disqualified from further transmission.
 * - [IDLE]: Terminal state for messages not queued for relay (e.g. received alert at maxHops).
 */
enum class DeliveryStatus {
    /**
     * Locally authored message stored durably, waiting for initial mesh transmission.
     */
    PENDING_SEND,

    /**
     * Remotely received message stored durably, waiting to be forwarded to mesh peers.
     */
    PENDING_FORWARD,

    /**
     * Outbound transmission is currently in flight or accepted by local transport.
     */
    SENDING,

    /**
     * Initial outbound transmission completed successfully according to the transport.
     * Retained for backward compatibility.
     */
    SENT,

    /**
     * Bytes have been transferred across the local wireless link to at least one immediate peer.
     * Note: Confirms link transfer to neighbor; remote application receipt and multi-hop
     * destination delivery are NOT confirmed by this state.
     */
    TRANSFERRED_TO_PEER,

    /**
     * Remote application receipt was explicitly acknowledged by a destination peer.
     */
    ACK_RECEIVED,

    /**
     * Mesh relay forwarding completed successfully according to the transport.
     */
    FORWARDED,

    /**
     * Previous transmission or relay attempt failed; waiting for backoff timer to retry.
     */
    RETRY_PENDING,

    /**
     * Retry attempts exhausted without success.
     */
    FAILED,

    /**
     * Message TTL has expired; excluded from transmission, forwarding, and retries.
     */
    EXPIRED,

    /**
     * Terminal state for messages not queued for relay (e.g. received alert that reached maxHops).
     */
    IDLE;

    val isPending: Boolean
        get() = this == PENDING_SEND || this == PENDING_FORWARD || this == RETRY_PENDING || this == SENDING

    val isTerminal: Boolean
        get() = this == SENT || this == TRANSFERRED_TO_PEER || this == ACK_RECEIVED || this == FORWARDED || this == FAILED || this == EXPIRED || this == IDLE
}
