package homes.snaix.app.yank.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {
    @Upsert suspend fun upsert(entity: HistoryEntity)

    @Query("SELECT * FROM history WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<HistoryEntity?>

    @Query("SELECT * FROM history WHERE archived = 0 AND pinAt IS NOT NULL ORDER BY pinAt ASC")
    fun observeReminders(): Flow<List<HistoryEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM history WHERE notificationId = :nid)")
    suspend fun hasNotification(nid: Int): Boolean

    @Query("SELECT * FROM history WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): HistoryEntity?

    @Query("""
        SELECT * FROM history
        WHERE archived = 0
          AND type != 'notes'
          AND (:typeFilter IS NULL OR type = :typeFilter)
          AND (:query IS NULL OR instr(LOWER(rawText), LOWER(:query)) > 0)
        ORDER BY createdAt DESC
    """)
    fun observeActivePinHistory(typeFilter: String?, query: String?): Flow<List<HistoryEntity>>

    @Query("""
        SELECT * FROM history
        WHERE type = 'notes'
          AND (:query IS NULL OR instr(LOWER(rawText), LOWER(:query)) > 0)
        ORDER BY createdAt DESC
    """)
    fun observeNotes(query: String?): Flow<List<HistoryEntity>>

    @Query("""
        SELECT * FROM history
        WHERE archived = 1
          AND (:query IS NULL OR instr(LOWER(rawText), LOWER(:query)) > 0)
        ORDER BY createdAt DESC
    """)
    fun observeArchived(query: String?): Flow<List<HistoryEntity>>

    @Query("""
        SELECT * FROM history
        WHERE archived = 0
          AND eventTime IS NOT NULL
          AND eventTime > :now
        ORDER BY eventTime ASC
    """)
    fun observeUpcoming(now: Long): Flow<List<HistoryEntity>>

    // A fully archived collection still needs its Archived tab.
    @Query("SELECT DISTINCT CASE WHEN archived THEN '' ELSE type END FROM history WHERE type != 'notes'")
    fun observeRecordTypes(): Flow<List<String>>

    @Query("UPDATE history SET archived = 1, pinAt = NULL WHERE id = :id")
    suspend fun setArchived(id: String)

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("""SELECT DISTINCT screenshotPath FROM history
        WHERE archived = 1 AND archiveAt < :before AND screenshotPath IS NOT NULL""")
    suspend fun expiredScreenshots(before: Long): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM history WHERE screenshotPath = :path)")
    suspend fun referencesImage(path: String): Boolean

    @Query("DELETE FROM dedup WHERE historyId IN (SELECT id FROM history WHERE archived = 1 AND archiveAt < :before)")
    suspend fun forgetExpired(before: Long)

    @Transaction
    suspend fun expireAndFindUnusedImages(before: Long): List<String> {
        val paths = expiredScreenshots(before)
        forgetExpired(before)
        deleteArchivedBefore(before)
        return paths.filterNot { referencesImage(it) }
    }

    @Query("DELETE FROM history WHERE archived = 1 AND archiveAt < :before")
    suspend fun deleteArchivedBefore(before: Long): Int
}
