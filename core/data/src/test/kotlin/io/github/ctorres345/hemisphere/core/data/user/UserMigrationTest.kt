package io.github.ctorres345.hemisphere.core.data.user

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The `user.db` migration harness (architecture §8). A new schema version adds a test here that
 * creates the old version, runs the migration with `runMigrationsAndValidate` and checks the rows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserMigrationTest {
    @get:Rule
    val helper =
        MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            UserDatabase::class.java,
            emptyList(),
            FrameworkSQLiteOpenHelperFactory(),
        )

    @Test
    fun `version 1 becomes version 2 with its folder views kept, and takes bookmarks`() {
        helper.createDatabase(NAME, 1).use { db ->
            db.execSQL(
                "INSERT INTO folder_view (entry_key, path_lookup, sort_field, descending) " +
                    "VALUES ('k', 'p', 'Size', 1)",
            )
        }

        helper.runMigrationsAndValidate(NAME, 2, true).use { db ->
            db.query("SELECT sort_field, descending FROM folder_view").use {
                it.moveToFirst()
                assertEquals("Size" to 1, it.getString(0) to it.getInt(1))
                assertEquals(1, it.count)
            }
            db.execSQL("INSERT INTO bookmark (path_key, path, name) VALUES ('k', 'p', 'ROMs')")
            assertThrows(SQLiteConstraintException::class.java) {
                db.execSQL("INSERT INTO bookmark (path_key, path, name) VALUES ('k', 'p', 'Again')")
            }
        }
    }

    @Test
    fun `version 2 becomes version 3 with its folder views and bookmarks kept, and takes a view`() {
        helper.createDatabase(NAME, 2).use { db ->
            db.execSQL(
                "INSERT INTO folder_view (entry_key, path_lookup, sort_field, descending) " +
                    "VALUES ('k', 'p', 'Size', 1)",
            )
            db.execSQL("INSERT INTO bookmark (path_key, path, name) VALUES ('k', 'p', 'ROMs')")
        }

        helper.runMigrationsAndValidate(NAME, 3, true).use { db ->
            db.query("SELECT sort_field, descending, view_mode FROM folder_view").use {
                it.moveToFirst()
                assertEquals(listOf("Size", "1", null), List(3, it::getString))
                assertEquals(1, it.count)
            }
            db.query("SELECT name FROM bookmark").use {
                it.moveToFirst()
                assertEquals("ROMs", it.getString(0))
            }
            db.execSQL("UPDATE folder_view SET view_mode = 'Grid'")
        }
    }

    @Test
    fun `a version 1 file opens in the app as it is built`() {
        helper.createDatabase(NAME, 1).close()

        val room =
            Room
                .databaseBuilder(
                    InstrumentationRegistry.getInstrumentation().targetContext,
                    UserDatabase::class.java,
                    NAME,
                ).build()
        assertEquals(3, room.openHelper.writableDatabase.version)
        room.close()
    }

    private companion object {
        const val NAME = "user-migration-test"
    }
}
