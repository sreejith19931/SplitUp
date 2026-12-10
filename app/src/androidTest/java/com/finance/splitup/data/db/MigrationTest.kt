package com.finance.splitup.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Gap #46: upgrades an old database and checks that no data is lost.
 *
 * The exported schemas are added to the androidTest assets in `build.gradle.kts`.
 * Run with: ./gradlew connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate25To26KeepsGroupDataAndAddsOwnerEmail() {
        val dbName = "migration-25-26"
        helper.createDatabase(dbName, 25).apply {
            execSQL(
                "INSERT INTO user_groups " +
                    "(id, name, type, members, pendingMembers, memberUids, memberEmails, expenses, " +
                    "createdBy, updatedAt, emoji, colorHex, isArchived, requireApproval, " +
                    "deletedExpenseIds, isDirty) VALUES " +
                    "('g1','Trip','Trip','[\"Sreejith\"]','[]','[]','[]','[]','Sreejith',1,'✈️','#3B82F6',0,1,'[]',1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 26, true, AppDatabase.MIGRATION_25_26)
        db.query("SELECT name, createdBy, ownerEmail FROM user_groups WHERE id = 'g1'").use { cursor ->
            assertTrue("the group row survives the upgrade", cursor.moveToFirst())
            assertEquals("Trip", cursor.getString(0))
            assertEquals("Sreejith", cursor.getString(1))
            assertEquals("", cursor.getString(2))
        }
    }
}
