package com.project.paperclip.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.project.paperclip.data.model.Folder
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolder(folder: Folder): Long

    @Update
    suspend fun updateFolder(folder: Folder): Int

    @Delete
    suspend fun deleteFolder(folder: Folder): Int

    @Query("SELECT * FROM folders ORDER BY name ASC")
    fun getAllFoldersFlow(): Flow<List<Folder>>

    @Query("SELECT * FROM folders")
    suspend fun getAllFolders(): List<Folder>

    /** Moves the subfolders of [parentId] into [newParentId] (null: top level). */
    @Query("UPDATE folders SET parentId = :newParentId WHERE parentId = :parentId")
    suspend fun reparentChildren(parentId: Long, newParentId: Long?): Int
}
