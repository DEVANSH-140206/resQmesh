package com.resqmesh.app.domain.model

/**
 * Categorizes the type of emergency being broadcast.
 */
enum class EmergencyType {
    SOS,
    MEDICAL,
    FIRE,
    ACCIDENT,
    TRAPPED_PERSON,
    VIOLENCE_SECURITY,
    NATURAL_DISASTER,
    OTHER;

    /**
     * Provides a default emergency priority for each emergency category.
     */
    val defaultPriority: EmergencyPriority
        get() = when (this) {
            SOS, TRAPPED_PERSON, VIOLENCE_SECURITY -> EmergencyPriority.CRITICAL
            MEDICAL, FIRE -> EmergencyPriority.HIGH
            ACCIDENT, NATURAL_DISASTER -> EmergencyPriority.MEDIUM
            OTHER -> EmergencyPriority.LOW
        }
}
