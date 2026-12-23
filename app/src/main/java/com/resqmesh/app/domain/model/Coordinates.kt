package com.resqmesh.app.domain.model

/**
 * Geographic coordinates representing a location on Earth.
 *
 * @param latitude Latitude in degrees, must be within [-90.0, 90.0].
 * @param longitude Longitude in degrees, must be within [-180.0, 180.0].
 */
data class Coordinates(
    val latitude: Double,
    val longitude: Double
) {
    init {
        require(isValid(latitude, longitude)) {
            "Invalid coordinates: latitude=$latitude (must be [-90, 90]), longitude=$longitude (must be [-180, 180])"
        }
    }

    companion object {
        const val MIN_LATITUDE = -90.0
        const val MAX_LATITUDE = 90.0
        const val MIN_LONGITUDE = -180.0
        const val MAX_LONGITUDE = 180.0

        fun isValid(latitude: Double?, longitude: Double?): Boolean {
            if (latitude == null || longitude == null) return false
            if (latitude.isNaN() || latitude.isInfinite()) return false
            if (longitude.isNaN() || longitude.isInfinite()) return false
            return latitude in MIN_LATITUDE..MAX_LATITUDE && longitude in MIN_LONGITUDE..MAX_LONGITUDE
        }

        fun createOrNull(latitude: Double?, longitude: Double?): Coordinates? {
            return if (isValid(latitude, longitude)) {
                Coordinates(latitude!!, longitude!!)
            } else {
                null
            }
        }
    }
}
