package com.resqmesh.app.gateway.data

import androidx.room.TypeConverter
import com.resqmesh.app.gateway.model.GatewayUploadStatus

class GatewayTypeConverters {

    @TypeConverter
    fun fromUploadStatus(status: GatewayUploadStatus): String = status.name

    @TypeConverter
    fun toUploadStatus(value: String): GatewayUploadStatus {
        return try {
            GatewayUploadStatus.valueOf(value)
        } catch (_: IllegalArgumentException) {
            GatewayUploadStatus.NOT_ELIGIBLE
        }
    }
}
