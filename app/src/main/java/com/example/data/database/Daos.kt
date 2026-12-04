package com.example.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ApiProfileDao {
    @Query("SELECT * FROM api_profiles ORDER BY isDefault DESC, updatedAt DESC")
    fun observeAllProfiles(): Flow<List<ApiProfileEntity>>

    @Query("SELECT * FROM api_profiles ORDER BY isDefault DESC, updatedAt DESC")
    suspend fun getAllProfilesOnce(): List<ApiProfileEntity>

    @Query("SELECT * FROM api_profiles WHERE isDefault = 1 LIMIT 1")
    fun observeDefaultProfile(): Flow<ApiProfileEntity?>

    @Query("SELECT * FROM api_profiles WHERE isDefault = 1 LIMIT 1")
    suspend fun getDefaultProfileOnce(): ApiProfileEntity?

    @Query("SELECT * FROM api_profiles WHERE id = :id LIMIT 1")
    suspend fun getProfileById(id: String): ApiProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: ApiProfileEntity)

    @Update
    suspend fun updateProfile(profile: ApiProfileEntity)

    @Query("DELETE FROM api_profiles WHERE id = :id")
    suspend fun deleteProfileById(id: String)

    @Query("UPDATE api_profiles SET isDefault = 0")
    suspend fun clearDefaultFlags()

    @Query("UPDATE api_profiles SET isDefault = 1 WHERE id = :id")
    suspend fun markDefault(id: String)

    @Transaction
    suspend fun setDefaultProfile(id: String) {
        clearDefaultFlags()
        markDefault(id)
    }

    @Query("DELETE FROM api_profiles")
    suspend fun deleteAllProfiles()
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_sessions WHERE isArchived = 0 ORDER BY isPinned DESC, updatedAt DESC")
    fun observeActiveSessions(): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions WHERE isArchived = 1 ORDER BY updatedAt DESC")
    fun observeArchivedSessions(): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions WHERE isFavorite = 1 AND isArchived = 0 ORDER BY isPinned DESC, updatedAt DESC")
    fun observeFavoriteSessions(): Flow<List<ChatSessionEntity>>

    @Query(
        """
        SELECT DISTINCT s.* FROM chat_sessions s
        LEFT JOIN chat_messages m ON s.id = m.sessionId
        WHERE s.title LIKE '%' || :query || '%'
           OR s.lastMessagePreview LIKE '%' || :query || '%'
           OR m.content LIKE '%' || :query || '%'
        ORDER BY s.isPinned DESC, s.updatedAt DESC
        """
    )
    fun searchSessions(query: String): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: String): ChatSessionEntity?

    @Query("SELECT * FROM chat_sessions ORDER BY updatedAt DESC")
    suspend fun getAllSessionsOnce(): List<ChatSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ChatSessionEntity)

    @Update
    suspend fun updateSession(session: ChatSessionEntity)

    @Query("DELETE FROM chat_sessions WHERE id = :sessionId")
    suspend fun deleteSessionById(sessionId: String)

    @Query("DELETE FROM chat_sessions")
    suspend fun deleteAllSessions()

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    fun observeMessages(sessionId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getMessagesOnce(sessionId: String): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity)

    @Update
    suspend fun updateMessage(message: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE id = :messageId")
    suspend fun deleteMessageById(messageId: String)

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId AND timestamp > :timestamp")
    suspend fun deleteMessagesAfter(sessionId: String, timestamp: Long)

    @Query("SELECT * FROM saved_items ORDER BY savedAt DESC")
    fun observeSavedItems(): Flow<List<SavedItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavedItem(item: SavedItemEntity)

    @Query("DELETE FROM saved_items WHERE id = :id")
    suspend fun deleteSavedItem(id: String)

    @Query("DELETE FROM saved_items")
    suspend fun deleteAllSavedItems()
}
