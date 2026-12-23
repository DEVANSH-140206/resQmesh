package com.resqmesh.app.ui.navigation

/**
 * Destinations for ResQMesh navigation hierarchy.
 */
sealed interface ResQMeshNavDestination {
    // Primary Destinations (Crimson & Coal Style 1)
    object Home : ResQMeshNavDestination
    object Nearby : ResQMeshNavDestination
    data class MeshJourney(val messageId: String? = null) : ResQMeshNavDestination

    // Compatibility / Sub-screens
    object Alerts : ResQMeshNavDestination
    object Gateway : ResQMeshNavDestination
    object Settings : ResQMeshNavDestination
    object CreateSos : ResQMeshNavDestination
    data class AlertDetail(val messageId: String) : ResQMeshNavDestination
}

enum class ResQMeshTab(val label: String) {
    HOME("SOS Home"),
    NEARBY("Nearby"),
    JOURNEY("Journey")
}
