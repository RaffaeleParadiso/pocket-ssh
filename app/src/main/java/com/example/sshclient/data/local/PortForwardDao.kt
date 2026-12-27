package com.example.sshclient.data.local

import androidx.room.*
import com.example.sshclient.data.model.PortForward
import kotlinx.coroutines.flow.Flow

@Dao
interface PortForwardDao {
    @Query("SELECT * FROM port_forwards WHERE profileId = :profileId ORDER BY id")
    fun observeForProfile(profileId: Int): Flow<List<PortForward>>

    @Query("SELECT * FROM port_forwards ORDER BY id")
    fun observeAll(): Flow<List<PortForward>>

    @Query("SELECT * FROM port_forwards WHERE profileId = :profileId")
    suspend fun listForProfile(profileId: Int): List<PortForward>

    @Query("SELECT * FROM port_forwards WHERE id = :id")
    suspend fun getById(id: Int): PortForward?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: PortForward): Long

    @Update
    suspend fun update(rule: PortForward)

    @Query("DELETE FROM port_forwards WHERE id = :id")
    suspend fun delete(id: Int)

    @Query("DELETE FROM port_forwards WHERE profileId = :profileId")
    suspend fun deleteForProfile(profileId: Int)
}
