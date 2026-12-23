package com.resqmesh.app.domain.model

/**
 * Priority levels for emergency messages.
 */
enum class EmergencyPriority(val level: Int) {
    LOW(1),
    MEDIUM(2),
    HIGH(3),
    CRITICAL(4);

    companion object {
        fun fromLevel(level: Int): EmergencyPriority {
            return entries.firstOrNull { it.level == level } ?: MEDIUM
        }
    }
}
