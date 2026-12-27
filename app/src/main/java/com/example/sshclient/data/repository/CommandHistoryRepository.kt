package com.example.sshclient.data.repository

import com.example.sshclient.data.local.CommandHistoryDao
import com.example.sshclient.data.model.CommandHistory
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CommandHistoryRepository @Inject constructor(
    private val dao: CommandHistoryDao
) {
    fun forProfile(profileId: Int, limit: Int = 500): Flow<List<CommandHistory>> =
        dao.observeForProfile(profileId, limit)

    fun recent(limit: Int = 200): Flow<List<CommandHistory>> = dao.observeRecent(limit)

    suspend fun record(profileId: Int, command: String) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return
        dao.insert(CommandHistory(profileId = profileId, command = trimmed))
    }

    suspend fun delete(id: Long) = dao.delete(id)
    suspend fun clearForProfile(profileId: Int) = dao.clearForProfile(profileId)
    suspend fun clearAll() = dao.clearAll()
}
