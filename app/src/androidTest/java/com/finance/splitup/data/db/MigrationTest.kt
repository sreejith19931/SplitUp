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

    @Test
    fun migrate26To27KeepsGroupDataAndAddsRemovedMemberKeys() {
        val dbName = "migration-26-27"
        helper.createDatabase(dbName, 26).apply {
            execSQL(
                "INSERT INTO user_groups " +
                    "(id, name, type, members, pendingMembers, memberUids, memberEmails, expenses, " +
                    "createdBy, ownerEmail, updatedAt, emoji, colorHex, isArchived, requireApproval, " +
                    "deletedExpenseIds, isDirty) VALUES " +
                    "('g1','Trip','Trip','[\"Sreejith\"]','[]','[]','[]','[]','Sreejith','sree@x.com',1,'✈️','#3B82F6',0,1,'[]',1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 27, true, AppDatabase.MIGRATION_26_27)
        db.query("SELECT name, ownerEmail, removedMemberKeys FROM user_groups WHERE id = 'g1'").use { cursor ->
            assertTrue("the group row survives the upgrade", cursor.moveToFirst())
            assertEquals("Trip", cursor.getString(0))
            assertEquals("sree@x.com", cursor.getString(1))
            assertEquals("[]", cursor.getString(2))
        }
    }

    @Test
    fun migrate27To28KeepsGroupDataAndAddsMemberAccounts() {
        val dbName = "migration-27-28"
        helper.createDatabase(dbName, 27).apply {
            execSQL(
                "INSERT INTO user_groups " +
                    "(id, name, type, members, pendingMembers, memberUids, memberEmails, expenses, " +
                    "createdBy, ownerEmail, updatedAt, emoji, colorHex, isArchived, requireApproval, " +
                    "deletedExpenseIds, removedMemberKeys, isDirty) VALUES " +
                    "('g1','Trip','Trip','[\"Sreejith\"]','[]','[]','[]','[]','Sreejith','sree@x.com',1,'✈️','#3B82F6',0,1,'[]','[]',1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 28, true, AppDatabase.MIGRATION_27_28)
        db.query("SELECT name, ownerEmail, removedMemberKeys, memberAccounts FROM user_groups WHERE id = 'g1'").use { cursor ->
            assertTrue("the group row survives the upgrade", cursor.moveToFirst())
            assertEquals("Trip", cursor.getString(0))
            assertEquals("sree@x.com", cursor.getString(1))
            assertEquals("[]", cursor.getString(2))
            assertEquals("[]", cursor.getString(3))
        }
    }

    @Test
    fun migrate28To29KeepsExpenseDataAndAddsFxColumns() {
        val dbName = "migration-28-29"
        helper.createDatabase(dbName, 28).apply {
            execSQL(
                "INSERT INTO expenses " +
                    "(id, title, amount, category, date, description, paidBy, currency, paymentMethod, " +
                    "lineItems, updatedAt, isDirty) VALUES " +
                    "('e1','Coffee',4.5,'Food','Today','','Sreejith','EUR (€)','Cash','[]',1,1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 29, true, AppDatabase.MIGRATION_28_29)
        db.query("SELECT title, amount, fxRateToEur, fxRateDate FROM expenses WHERE id = 'e1'").use { cursor ->
            assertTrue("the expense row survives the upgrade", cursor.moveToFirst())
            assertEquals("Coffee", cursor.getString(0))
            assertEquals(4.5, cursor.getDouble(1), 0.0001)
            assertEquals(0.0, cursor.getDouble(2), 0.0001)
            assertEquals(0L, cursor.getLong(3))
        }
    }

    /**
     * The whole chain from the oldest exported schema (21) to the current
     * version (29). A user who skipped many releases must not crash at start.
     */
    @Test
    fun fullUpgradeFrom21To29KeepsTheGroupRow() {
        val dbName = "migration-21-29"
        helper.createDatabase(dbName, 21).apply {
            execSQL(
                "INSERT INTO user_groups " +
                    "(id, name, type, members, pendingMembers, memberUids, memberEmails, expenses, " +
                    "createdBy, updatedAt, emoji, colorHex, isArchived, requireApproval, isDirty) VALUES " +
                    "('g1','Trip','Trip','[\"Sreejith\"]','[]','[]','[]','[]','Sreejith',1,'✈️','#3B82F6',0,1,1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 29, true, *AppDatabase.MIGRATIONS)
        db.query(
            "SELECT name, createdBy, ownerEmail, removedMemberKeys, memberAccounts FROM user_groups WHERE id = 'g1'"
        ).use { cursor ->
            assertTrue("the group row survives the full upgrade", cursor.moveToFirst())
            assertEquals("Trip", cursor.getString(0))
            assertEquals("Sreejith", cursor.getString(1))
            assertEquals("", cursor.getString(2))
            assertEquals("[]", cursor.getString(3))
            assertEquals("[]", cursor.getString(4))
        }
    }
}
