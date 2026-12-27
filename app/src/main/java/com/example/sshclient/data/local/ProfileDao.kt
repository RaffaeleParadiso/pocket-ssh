package com.example.sshclient.data.local

import androidx.room.*
import com.example.sshclient.data.model.SshProfile
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles ORDER BY lastConnected DESC")
    fun observeAll(): Flow<List<SshProfile>>

    @Query("SELECT * FROM profiles ORDER BY label")
    suspend fun allSnapshot(): List<SshProfile>

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun getById(id: Int): SshProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: SshProfile): Long

    @Update
    suspend fun update(profile: SshProfile)

    @Query("DELETE FROM profiles WHERE id = :id")
    suspend fun delete(id: Int)

    @Query("UPDATE profiles SET lastConnected = :timestamp WHERE id = :id")
    suspend fun updateLastConnected(id: Int, timestamp: Long)

    @Query("UPDATE profiles SET lastSftpPath = :path WHERE id = :id")
    suspend fun updateSftpPath(id: Int, path: String)
}
