package com.resqmesh.app.gateway.model

/**
 * Represents the persistent lifecycle state of an emergency incident within the
 * Gateway Outbox queue for backend uplink.
 *
 * ## Architectural Decoupling:
 * This lifecycle is strictly separate and independent from the mesh delivery status
 * ([com.resqmesh.app.domain.model.DeliveryStatus]).
 * - A successful Nearby broadcast does NOT imply backend upload.
 * - A successful backend upload does NOT modify mesh delivery status.
 */
enum class GatewayUploadStatus {
    /**
     * Alert was created or received on a node that is currently in Normal Mesh mode,
     * or is ineligible for uplink.
     */
    NOT_ELIGIBLE,

    /**
     * Alert is queued in the durable outbox awaiting internet connectivity or scheduler pick-up.
     */
    PENDING_UPLOAD,

    /**
     * Alert HTTP transmission to Supabase is actively in flight.
     */
    UPLOADING,

    /**
     * Alert was successfully received and acknowledged by Supabase (or confirmed duplicate acceptance).
     */
    UPLOADED,

    /**
     * Alert upload encountered a transient network or server error and is scheduled
     * for backoff retry.
     */
    RETRY_PENDING,

    /**
     * Alert upload encountered an unrecoverable error (e.g. missing credentials or permanent HTTP 400/401/403).
     * Retained permanently for diagnostic inspection.
     */
    UPLOAD_FAILED
}
