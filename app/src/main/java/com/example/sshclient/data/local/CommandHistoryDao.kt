package com.example.sshclient.data.local

import androidx.room.*
import com.example.sshclient.data.model.CommandHistory
import kotlinx.coroutines.flow.Flow

@Dao
interface CommandHistoryDao {
    @Query("SELECT * FROM command_history WHERE profileId = :profileId ORDER BY timestamp DESC LIMIT :limit")
    fun observeForProfile(profileId: Int, limit: Int = 500): Flow<List<CommandHistory>>

    @Query("SELECT * FROM command_history ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<CommandHistory>>

    @Insert
    suspend fun insert(row: CommandHistory): Long

    @Query("DELETE FROM command_history WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM command_history WHERE profileId = :profileId")
    suspend fun clearForProfile(profileId: Int)

    @Query("DELETE FROM command_history")
    suspend fun clearAll()
}
