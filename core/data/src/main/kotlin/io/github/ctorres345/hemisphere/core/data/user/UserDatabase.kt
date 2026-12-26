package io.github.ctorres345.hemisphere.core.data.user

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * One folder's saved view. [entryKey] is the folder's `EntryKey` in its v1 text form and is what
 * lookups use. [pathLookup] is the folder's `FsPath` text without its ref, which finds the row again
 * when the key no longer matches. [viewMode] is null when the user chose only a sort.
 */
@Entity(tableName = "folder_view", indices = [Index(value = ["path_lookup"])])
internal data class FolderViewEntity(
    @PrimaryKey @ColumnInfo(name = "entry_key") val entryKey: String,
    @ColumnInfo(name = "path_lookup") val pathLookup: String,
    @ColumnInfo(name = "sort_field") val sortField: String,
    val descending: Boolean,
    @ColumnInfo(name = "view_mode") val viewMode: String? = null,
)

@Dao
internal interface FolderViewDao {
    /**
     * The row saved under [entryKey], else one saved for the same path under another key (a refreshed
     * ref, or a key whose case fold changed). Reading never moves a row, so panes that hold the same
     * folder under different keys all see it.
     */
    @Query(
        "SELECT * FROM folder_view WHERE entry_key = :entryKey OR path_lookup = :pathLookup " +
            "ORDER BY entry_key = :entryKey DESC LIMIT 1",
    )
    fun observe(
        entryKey: String,
        pathLookup: String,
    ): Flow<FolderViewEntity?>

    @Query(
        "SELECT * FROM folder_view WHERE entry_key = :entryKey OR path_lookup = :pathLookup " +
            "ORDER BY entry_key = :entryKey DESC LIMIT 1",
    )
    suspend fun find(
        entryKey: String,
        pathLookup: String,
    ): FolderViewEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(row: FolderViewEntity)

    @Query("DELETE FROM folder_view WHERE entry_key = :entryKey OR path_lookup = :pathLookup")
    suspend fun delete(
        entryKey: String,
        pathLookup: String,
    )

    /**
     * Applies [choice] to the row of the folder that [unset] names, which is that row with nothing chosen in it.
     * Keeps one row per folder, under its key of now, and none for a folder with nothing chosen.
     */
    @Transaction
    suspend fun change(
        unset: FolderViewEntity,
        choice: (FolderViewEntity) -> FolderViewEntity,
    ) {
        val before = find(unset.entryKey, unset.pathLookup) ?: unset
        val row = choice(before).copy(entryKey = unset.entryKey, pathLookup = unset.pathLookup)
        delete(row.entryKey, row.pathLookup)
        if (row != unset) insert(row)
    }
}

/**
 * One bookmarked folder. [path] is the folder's `FsPath` text without its ref, and [pathKey] the `EntryKey` of that in
 * its v1 text form, so a folder has one row however its name was typed.
 */
@Entity(tableName = "bookmark", indices = [Index(value = ["path_key"], unique = true)])
internal data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "path_key") val pathKey: String,
    val path: String,
    val name: String,
)

@Dao
internal interface BookmarkDao {
    /** In the order they were added. */
    @Query("SELECT * FROM bookmark ORDER BY id")
    fun observe(): Flow<List<BookmarkEntity>>

    /** The new row's id, or -1 when the folder has a row already. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: BookmarkEntity): Long

    @Query("UPDATE bookmark SET name = :name WHERE id = :id")
    suspend fun rename(
        id: Long,
        name: String,
    )

    @Query("DELETE FROM bookmark WHERE id = :id")
    suspend fun delete(id: Long)
}

/**
 * `user.db` (architecture §8): what the user chose, such as per-folder views and bookmarks. It holds folder paths,
 * so it is never cloud backed up (ADR 0008). Schemas are exported to `core/data/schemas`.
 */
@Database(
    entities = [FolderViewEntity::class, BookmarkEntity::class],
    version = 3,
    exportSchema = true,
    // Version 2 adds the bookmarks, version 3 how a folder shows.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
internal abstract class UserDatabase : RoomDatabase() {
    abstract fun folderViews(): FolderViewDao

    abstract fun bookmarks(): BookmarkDao

    companion object {
        const val FILE_NAME = "user.db"
    }
}
