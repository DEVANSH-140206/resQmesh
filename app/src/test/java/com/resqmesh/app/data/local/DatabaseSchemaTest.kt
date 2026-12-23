package com.resqmesh.app.data.local

import android.content.Context
import android.database.Cursor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Verifies that the Room database schema (version, table structure, indexes) matches
 * what the exported `1.json` schema declares — a lightweight "migration readiness" check
 * that runs entirely on the JVM via Robolectric.
 *
 * ## What this tests
 * - Room opens the database at the correct schema version (1) without errors.
 * - All 19 expected columns are present in `emergency_messages`.
 * - `messageId` is the sole primary key.
 * - All five operational indexes are present.
 * - The DAO layer is accessible after `buildInMemory()`.
 *
 * ## Adding proper migration tests for v2+
 * When schema version increments, add an `androidTest/` class using
 * `androidx.room.testing.MigrationTestHelper`. That class writes real on-disk
 * SQLite files and verifies that existing rows survive the migration, which
 * requires an instrumented runner (Robolectric cannot simulate the file-system
 * behaviour of `SupportSQLiteOpenHelper`). The `room-testing` dependency and
 * the `schemas/` test-assets source set are already wired in `build.gradle.kts`.
 */
@RunWith(RobolectricTestRunner::class)
class DatabaseSchemaTest {

    private lateinit var database: ResQMeshDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(
            context,
            ResQMeshDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        if (::database.isInitialized && database.isOpen) {
            database.close()
        }
    }

    // -----------------------------------------------------------------------------------------
    // 1. Version
    // -----------------------------------------------------------------------------------------

    @Test
    fun schema_version_isOne() {
        val version = database.openHelper.readableDatabase.version
        assertEquals(
            "Database must report schema version 1 (the first public release baseline).",
            1,
            version
        )
    }

    // -----------------------------------------------------------------------------------------
    // 2. Row count on fresh open
    // -----------------------------------------------------------------------------------------

    @Test
    fun emergencyMessages_table_startsEmpty() = runTest {
        val count = database.emergencyMessageDao().getCount()
        assertEquals("Fresh in-memory database must have 0 rows.", 0, count)
    }

    // -----------------------------------------------------------------------------------------
    // 3. All columns present
    // -----------------------------------------------------------------------------------------

    @Test
    fun emergencyMessages_allExpectedColumns_present() {
        val db = database.openHelper.readableDatabase
        val cursor: Cursor = db.query("PRAGMA table_info(emergency_messages)")

        val columnNames = buildSet<String> {
            while (cursor.moveToNext()) {
                add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
            }
        }
        cursor.close()

        val required = setOf(
            "messageId",
            "senderId",
            "emergencyType",
            "message",
            "latitude",
            "longitude",
            "timestamp",
            "hopCount",
            "maxHops",
            "expiresAt",
            "priority",
            "origin",
            "deliveryStatus",
            "isProcessed",
            "attemptCount",
            "lastAttemptTimestamp",
            "nextRetryTimestamp",
            "lastFailureReason",
            "preparedNextHopCount"
        )

        val missing = required - columnNames
        assertEquals(
            "Schema v1 is missing columns: $missing. " +
                "Bump the DB version and define a Migration if a column was intentionally added.",
            emptySet<String>(),
            missing
        )
    }

    // -----------------------------------------------------------------------------------------
    // 4. Primary key
    // -----------------------------------------------------------------------------------------

    @Test
    fun emergencyMessages_messageId_isPrimaryKey() {
        val db = database.openHelper.readableDatabase
        val cursor: Cursor = db.query("PRAGMA table_info(emergency_messages)")

        var primaryKeyColumn: String? = null
        while (cursor.moveToNext()) {
            val pkFlag = cursor.getInt(cursor.getColumnIndexOrThrow("pk"))
            if (pkFlag == 1) {
                primaryKeyColumn = cursor.getString(cursor.getColumnIndexOrThrow("name"))
            }
        }
        cursor.close()

        assertEquals("messageId must be the sole primary key.", "messageId", primaryKeyColumn)
    }

    // -----------------------------------------------------------------------------------------
    // 5. All five operational indexes
    // -----------------------------------------------------------------------------------------

    @Test
    fun emergencyMessages_allExpectedIndexes_present() {
        val db = database.openHelper.readableDatabase
        val cursor: Cursor = db.query(
            "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'emergency_messages'"
        )

        val indexes = buildSet<String> {
            while (cursor.moveToNext()) {
                add(cursor.getString(0))
            }
        }
        cursor.close()

        val required = setOf(
            "index_emergency_messages_messageId",
            "index_emergency_messages_deliveryStatus",
            "index_emergency_messages_origin",
            "index_emergency_messages_expiresAt",
            "index_emergency_messages_timestamp"
        )

        val missing = required - indexes
        assertEquals(
            "Schema v1 indexes missing: $missing. " +
                "Verify @Index annotations on MessageRecordEntity.",
            emptySet<String>(),
            missing
        )
    }

    // -----------------------------------------------------------------------------------------
    // 6. DAO accessible via buildInMemory()
    // -----------------------------------------------------------------------------------------

    @Test
    fun buildInMemory_daoIsAccessible() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = ResQMeshDatabase.buildInMemory(context)
        try {
            assertNotNull("DAO must not be null after buildInMemory().", db.emergencyMessageDao())
        } finally {
            db.close()
        }
    }
}
