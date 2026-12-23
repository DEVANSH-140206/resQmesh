package com.resqmesh.app.data.local.hop

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Real mesh hop lifecycle event types.
 */
enum class HopEventType {
    CREATED,
    SENT_TO_PEER,
    RECEIVED_FROM_PEER,
    FORWARDED_TO_PEER,
    GATEWAY_UPLOADED
}

/**
 * Domain model representing a confirmed real message-hop or creation/uplink event.
 */
data class MessageHopEvent(
    val id: String = UUID.randomUUID().toString(),
    val messageId: String,
    val senderDevice: String,
    val receivingDevice: String,
    val hopNumber: Int,
    val timestamp: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val eventType: HopEventType
)

@Entity(
    tableName = "message_hops",
    indices = [
        Index(value = ["messageId"]),
        Index(value = ["timestamp"])
    ]
)
data class MessageHopEntity(
    @PrimaryKey
    val id: String,
    val messageId: String,
    val senderDevice: String,
    val receivingDevice: String,
    val hopNumber: Int,
    val timestamp: Long,
    val latitude: Double?,
    val longitude: Double?,
    val eventType: HopEventType
) {
    fun toDomain(): MessageHopEvent = MessageHopEvent(
        id = id,
        messageId = messageId,
        senderDevice = senderDevice,
        receivingDevice = receivingDevice,
        hopNumber = hopNumber,
        timestamp = timestamp,
        latitude = latitude,
        longitude = longitude,
        eventType = eventType
    )

    companion object {
        fun fromDomain(event: MessageHopEvent): MessageHopEntity = MessageHopEntity(
            id = event.id,
            messageId = event.messageId,
            senderDevice = event.senderDevice,
            receivingDevice = event.receivingDevice,
            hopNumber = event.hopNumber,
            timestamp = event.timestamp,
            latitude = event.latitude,
            longitude = event.longitude,
            eventType = event.eventType
        )
    }
}

class HopTypeConverters {
    @TypeConverter
    fun fromHopEventType(value: HopEventType): String = value.name

    @TypeConverter
    fun toHopEventType(value: String): HopEventType =
        HopEventType.entries.firstOrNull { it.name == value } ?: HopEventType.CREATED
}

@Dao
interface MessageHopDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MessageHopEntity)

    @Query("SELECT * FROM message_hops WHERE messageId = :messageId ORDER BY timestamp ASC, hopNumber ASC")
    fun observeHopsForMessage(messageId: String): Flow<List<MessageHopEntity>>

    @Query("SELECT * FROM message_hops WHERE messageId = :messageId ORDER BY timestamp ASC, hopNumber ASC")
    suspend fun getHopsForMessage(messageId: String): List<MessageHopEntity>

    @Query("SELECT * FROM message_hops ORDER BY timestamp DESC")
    fun observeAllHops(): Flow<List<MessageHopEntity>>

    @Query("DELETE FROM message_hops WHERE messageId = :messageId")
    suspend fun deleteHopsForMessage(messageId: String): Int

    @Query("DELETE FROM message_hops")
    suspend fun clearAllHops(): Int
}

/**
 * Dedicated isolated Room database storing real message-hop history locally.
 * Keeps [com.resqmesh.app.data.local.database.ResQMeshDatabase] v1 schema completely intact.
 */
@Database(
    entities = [MessageHopEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(HopTypeConverters::class)
abstract class MeshHopDatabase : RoomDatabase() {
    abstract fun messageHopDao(): MessageHopDao

    companion object {
        private const val DATABASE_NAME = "resqmesh_hop_history.db"

        fun buildDatabase(context: Context): MeshHopDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                MeshHopDatabase::class.java,
                DATABASE_NAME
            )
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
        }

        fun buildInMemory(context: Context): MeshHopDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                MeshHopDatabase::class.java
            ).allowMainThreadQueries().build()
        }
    }
}

interface MessageHopRepository {
    suspend fun recordHop(event: MessageHopEvent)
    fun observeHopsForMessage(messageId: String): Flow<List<MessageHopEvent>>
    suspend fun getHopsForMessage(messageId: String): List<MessageHopEvent>
    fun observeAllHops(): Flow<List<MessageHopEvent>>
    suspend fun deleteHopsForMessage(messageId: String): Boolean
}

class RoomMessageHopRepository(
    private val dao: MessageHopDao
) : MessageHopRepository {
    override suspend fun recordHop(event: MessageHopEvent) {
        // Deterministic ID prevents duplicate hops for the same message, sender, receiver, and event type.
        // Retries and repeated callbacks idempotently update the confirmed hop without creating duplicates.
        val deterministicId = "${event.messageId}_${event.senderDevice}_${event.receivingDevice}_${event.eventType.name}"
        dao.insert(MessageHopEntity.fromDomain(event.copy(id = deterministicId)))
    }

    override fun observeHopsForMessage(messageId: String): Flow<List<MessageHopEvent>> {
        return dao.observeHopsForMessage(messageId).map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getHopsForMessage(messageId: String): List<MessageHopEvent> {
        return dao.getHopsForMessage(messageId).map { it.toDomain() }
    }

    override fun observeAllHops(): Flow<List<MessageHopEvent>> {
        return dao.observeAllHops().map { list -> list.map { it.toDomain() } }
    }

    override suspend fun deleteHopsForMessage(messageId: String): Boolean {
        return dao.deleteHopsForMessage(messageId) > 0
    }
}
