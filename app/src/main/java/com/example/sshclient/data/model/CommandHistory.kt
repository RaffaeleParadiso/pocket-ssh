package com.example.sshclient.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "command_history")
data class CommandHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Int,
    val command: String,
    val timestamp: Long = System.currentTimeMillis()
)
