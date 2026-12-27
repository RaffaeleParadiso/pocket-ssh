package com.example.sshclient.data.local

import androidx.room.*
import com.example.sshclient.data.model.ManagedKey
import kotlinx.coroutines.flow.Flow

@Dao
interface ManagedKeyDao {
    @Query("SELECT * FROM managed_keys ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ManagedKey>>

    @Query("SELECT * FROM managed_keys WHERE id = :id")
    suspend fun getById(id: Int): ManagedKey?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(key: ManagedKey): Long

    @Update
    suspend fun update(key: ManagedKey)

    @Query("DELETE FROM managed_keys WHERE id = :id")
    suspend fun delete(id: Int)
}
