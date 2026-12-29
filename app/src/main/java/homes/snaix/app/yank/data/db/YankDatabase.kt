package homes.snaix.app.yank.data.db

import androidx.room.Database
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import homes.snaix.app.yank.domain.schema.Recognition
import homes.snaix.app.yank.domain.schema.RecognitionJson
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [HistoryEntity::class, DedupEntity::class],
    version = 2,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class YankDatabase : RoomDatabase() {
    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE history ADD COLUMN notificationId INTEGER")
                db.execSQL("ALTER TABLE history ADD COLUMN pinAt INTEGER")
                db.execSQL("""UPDATE history SET
                    notificationId = (SELECT notificationId FROM dedup WHERE historyId = history.id LIMIT 1),
                    pinAt = createdAt WHERE archived = 0 AND type != 'notes'""")
                db.query("""SELECT id, rawJson, eventTime FROM history
                    WHERE type = '待办' AND archived = 0 AND eventTime IS NOT NULL""").use { rows ->
                    while (rows.moveToNext()) {
                        val todo = runCatching {
                            RecognitionJson.decodeFromString<Recognition>(rows.getString(1)) as? Recognition.Todo
                        }.getOrNull() ?: continue
                        db.execSQL("UPDATE history SET pinAt = ? WHERE id = ?", arrayOf(
                            rows.getLong(2) - todo.pinLeadMinutes * 60_000L, rows.getString(0)
                        ))
                    }
                }
            }
        }
    }

    abstract fun historyDao(): HistoryDao
    abstract fun dedupDao(): DedupDao
}
