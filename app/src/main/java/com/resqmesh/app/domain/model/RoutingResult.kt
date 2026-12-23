package com.resqmesh.app.domain.model

/**
 * Result of evaluating an incoming emergency message by the message engine.
 *
 * @property decision Routing decision outcome (ACCEPT or specific REJECT_* reason).
 * @property message The evaluated original emergency message (if structurally parsable).
 * @property forwardedMessage The prepared next-hop message with incremented hop count (if ACCEPT).
 * @property reason Human-readable diagnostic description of the decision.
 */
data class RoutingResult(
    val decision: RoutingDecision,
    val message: EmergencyMessage? = null,
    val forwardedMessage: EmergencyMessage? = null,
    val reason: String? = null
) {
    val isAccepted: Boolean
        get() = decision == RoutingDecision.ACCEPT

    val canForward: Boolean
        get() = forwardedMessage != null

    companion object {
        fun accept(original: EmergencyMessage, forwarded: EmergencyMessage?): RoutingResult =
            RoutingResult(
                decision = RoutingDecision.ACCEPT,
                message = original,
                forwardedMessage = forwarded,
                reason = "Message accepted."
            )

        fun duplicate(message: EmergencyMessage? = null): RoutingResult =
            RoutingResult(
                decision = RoutingDecision.REJECT_DUPLICATE,
                message = message,
                reason = "Message has already been processed."
            )

        fun expired(message: EmergencyMessage? = null, currentTime: Long): RoutingResult =
            RoutingResult(
                decision = RoutingDecision.REJECT_EXPIRED,
                message = message,
                reason = "Message expired (expiresAt=${message?.expiresAt}, now=$currentTime)."
            )

        fun hopLimitExceeded(message: EmergencyMessage? = null): RoutingResult =
            RoutingResult(
                decision = RoutingDecision.REJECT_HOP_LIMIT,
                message = message,
                reason = "Message hop limit reached or exceeded (hops=${message?.hopCount}, maxHops=${message?.maxHops})."
            )

        fun invalid(reason: String, message: EmergencyMessage? = null): RoutingResult =
            RoutingResult(
                decision = RoutingDecision.REJECT_INVALID,
                message = message,
                reason = reason
            )
    }
}
