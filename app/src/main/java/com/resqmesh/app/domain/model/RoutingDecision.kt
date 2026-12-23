package com.resqmesh.app.domain.model

/**
 * Outcomes of routing evaluations for an emergency message.
 */
enum class RoutingDecision {
    /**
     * Message is valid, unexpired, previously unprocessed, and eligible for local handling and relay.
     */
    ACCEPT,

    /**
     * Message has already been seen or processed by this device; dropped to avoid broadcast loops.
     */
    REJECT_DUPLICATE,

    /**
     * Message has exceeded its expiration timestamp; dropped.
     */
    REJECT_EXPIRED,

    /**
     * Message hop count has reached or exceeded the permitted maximum hops; dropped to limit flood scope.
     */
    REJECT_HOP_LIMIT,

    /**
     * Message payload or attributes are malformed or invalid; dropped safely.
     */
    REJECT_INVALID
}
