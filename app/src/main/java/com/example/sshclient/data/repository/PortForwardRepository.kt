package com.example.sshclient.data.repository

import com.example.sshclient.data.local.PortForwardDao
import com.example.sshclient.data.model.PortForward
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PortForwardRepository @Inject constructor(
    private val dao: PortForwardDao
) {
    fun forProfile(profileId: Int): Flow<List<PortForward>> = dao.observeForProfile(profileId)
    fun all(): Flow<List<PortForward>> = dao.observeAll()
    suspend fun listFor(profileId: Int): List<PortForward> = dao.listForProfile(profileId)
    suspend fun save(rule: PortForward): Long = dao.insert(rule)
    suspend fun update(rule: PortForward) = dao.update(rule)
    suspend fun delete(id: Int) = dao.delete(id)
    suspend fun deleteForProfile(profileId: Int) = dao.deleteForProfile(profileId)
}
