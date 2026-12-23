package com.resqmesh.app.data.local.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.resqmesh.app.data.local.converter.RoomTypeConverters
import com.resqmesh.app.data.local.dao.EmergencyMessageDao
import com.resqmesh.app.data.local.entity.MessageRecordEntity

/**
 * Primary persistent Room database for ResQMesh.
 *
 * ## Schema versioning
 * - **Version 1** (current, first public release): Baseline schema exported to
 *   `app/schemas/com.resqmesh.app.data.local.database.ResQMeshDatabase/1.json`.
 *   No migration objects are needed for v1 — there is no prior version to migrate from.
 *
 * ## Adding future migrations
 * When the schema changes (new column, table, index), follow these steps:
 * 1. Increment `version` in the `@Database` annotation.
 * 2. Create a `val MIGRATION_N_to_M = Migration(N, M) { db -> ... }` constant below.
 * 3. Pass it to [buildDatabase] via `.addMigrations(MIGRATION_N_to_M)`.
 * 4. Run `./gradlew :app:kspDebugKotlin` to regenerate and export the new schema JSON.
 * 5. Add a migration test in `DatabaseMigrationTest` using `MigrationTestHelper`.
 *
 * **Never** use `fallbackToDestructiveMigration()` on production builds — emergency
 * messages queued for delivery must survive app upgrades.
 */
@Database(
    entities = [MessageRecordEntity::class],
    version = 1,
    exportSchema = true
)
@TypeConverters(RoomTypeConverters::class)
abstract class ResQMeshDatabase : RoomDatabase() {

    abstract fun emergencyMessageDao(): EmergencyMessageDao

    companion object {
        const val DATABASE_NAME = "resqmesh_emergency.db"

        // -----------------------------------------------------------------------------------------
        // Migration objects — none required for v1 (first release).
        // Add MIGRATION_1_2, MIGRATION_2_3, … here as the schema evolves.
        // -----------------------------------------------------------------------------------------

        /**
         * Builds the persistent production database.
         *
         * [fallbackToDestructiveMigrationOnDowngrade] is included solely as a safety net
         * against accidental downgrades (e.g., sideloading an older APK). It does **not**
         * affect forward upgrades — explicit [Migration] objects are always required.
         */
        fun buildDatabase(context: Context): ResQMeshDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                ResQMeshDatabase::class.java,
                DATABASE_NAME
            )
                // Safety net: wipe only if the installed DB version is *newer* than the
                // app's compiled schema (i.e., someone sideloaded a downgraded APK).
                // Forward migrations always require an explicit Migration object.
                // dropAllTables = true so that any orphaned tables from a downgraded APK
                // are also cleared, leaving no stale data behind.
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
        }

        /**
         * Builds an isolated in-memory database for testing and verification.
         */
        fun buildInMemory(context: Context): ResQMeshDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                ResQMeshDatabase::class.java
            ).allowMainThreadQueries().build()
        }
    }
}
