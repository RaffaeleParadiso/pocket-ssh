package com.example.sshclient.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "snippets")
data class CommandSnippet(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val label: String,
    val command: String,
    val description: String = "",
    val tags: String = "",
    val isFavorite: Boolean = false,
    val usageCount: Int = 0,
    val lastUsed: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun variables(): List<String> =
        Regex("""\{(\w+)\}""").findAll(command)
            .map { it.groupValues[1] }.distinct().toList()

    fun hasVariables(): Boolean = variables().isNotEmpty()

    fun resolve(vars: Map<String, String>): String =
        vars.entries.fold(command) { cmd, (k, v) -> cmd.replace("{$k}", v) }

    fun tagList(): List<String> =
        tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}
