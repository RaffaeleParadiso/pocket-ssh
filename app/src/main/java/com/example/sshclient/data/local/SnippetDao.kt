package com.example.sshclient.data.local

import androidx.room.*
import com.example.sshclient.data.model.CommandSnippet
import kotlinx.coroutines.flow.Flow

@Dao
interface SnippetDao {
    @Query("SELECT * FROM snippets ORDER BY isFavorite DESC, label ASC")
    fun observeAll(): Flow<List<CommandSnippet>>

    @Query("""
        SELECT * FROM snippets
        WHERE (:query = '' OR label LIKE '%' || :query || '%' OR command LIKE '%' || :query || '%' OR tags LIKE '%' || :query || '%')
        AND (:tag = '' OR tags LIKE '%' || :tag || '%')
        ORDER BY isFavorite DESC, label ASC
    """)
    fun observeFiltered(query: String, tag: String): Flow<List<CommandSnippet>>

    @Query("SELECT tags FROM snippets WHERE tags != ''")
    fun observeRawTags(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(snippet: CommandSnippet): Long

    @Update
    suspend fun update(snippet: CommandSnippet)

    @Query("DELETE FROM snippets WHERE id = :id")
    suspend fun delete(id: Int)

    @Query("UPDATE snippets SET usageCount = usageCount + 1, lastUsed = :timestamp WHERE id = :id")
    suspend fun recordUsage(id: Int, timestamp: Long)

    @Query("UPDATE snippets SET isFavorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: Int, fav: Boolean)

    @Insert
    suspend fun insertAll(snippets: List<CommandSnippet>)

    @Query("SELECT COUNT(*) FROM snippets")
    suspend fun count(): Int

    @Query("SELECT label FROM snippets")
    suspend fun allLabels(): List<String>
}
