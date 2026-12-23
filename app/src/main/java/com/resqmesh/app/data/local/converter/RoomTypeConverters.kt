package com.resqmesh.app.data.local.converter

import androidx.room.TypeConverter
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin

/**
 * Type converters for persisting domain enum models in Room SQLite tables.
 */
class RoomTypeConverters {

    @TypeConverter
    fun fromEmergencyType(type: EmergencyType?): String? = type?.name

    @TypeConverter
    fun toEmergencyType(value: String?): EmergencyType? =
        value?.let { runCatching { EmergencyType.valueOf(it) }.getOrDefault(EmergencyType.OTHER) }

    @TypeConverter
    fun fromEmergencyPriority(priority: EmergencyPriority?): String? = priority?.name

    @TypeConverter
    fun toEmergencyPriority(value: String?): EmergencyPriority? =
        value?.let { runCatching { EmergencyPriority.valueOf(it) }.getOrDefault(EmergencyPriority.MEDIUM) }

    @TypeConverter
    fun fromMessageOrigin(origin: MessageOrigin?): String? = origin?.name

    @TypeConverter
    fun toMessageOrigin(value: String?): MessageOrigin? =
        value?.let { runCatching { MessageOrigin.valueOf(it) }.getOrDefault(MessageOrigin.RECEIVED_REMOTELY) }

    @TypeConverter
    fun fromDeliveryStatus(status: DeliveryStatus?): String? = status?.name

    @TypeConverter
    fun toDeliveryStatus(value: String?): DeliveryStatus? =
        value?.let { runCatching { DeliveryStatus.valueOf(it) }.getOrDefault(DeliveryStatus.IDLE) }
}
