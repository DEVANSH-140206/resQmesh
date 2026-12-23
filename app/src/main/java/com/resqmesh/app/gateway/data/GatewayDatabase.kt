package com.resqmesh.app.gateway.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * Dedicated Room database managing the durable Gateway Outbox.
 *
 * Logically and physically isolated from [com.resqmesh.app.data.local.database.ResQMeshDatabase]
 * to ensure that offline mesh routing and local storage are never compromised by backend operations.
 */
@Database(
    entities = [GatewayOutboxEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(GatewayTypeConverters::class)
abstract class GatewayDatabase : RoomDatabase() {

    abstract fun gatewayOutboxDao(): GatewayOutboxDao

    companion object {
        const val DATABASE_NAME = "resqmesh_gateway_outbox.db"

        fun buildDatabase(context: Context): GatewayDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                GatewayDatabase::class.java,
                DATABASE_NAME
            )
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
        }

        fun buildInMemory(context: Context): GatewayDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                GatewayDatabase::class.java
            ).allowMainThreadQueries().build()
        }
    }
}
