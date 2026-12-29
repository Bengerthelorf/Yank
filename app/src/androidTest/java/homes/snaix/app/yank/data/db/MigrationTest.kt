package homes.snaix.app.yank.data.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule val helper = MigrationTestHelper(instrumentation, YankDatabase::class.java)

    @Test fun v1RowsRemainReadableAndTodoKeepsLeadTime() = runTest {
        val name = "upgrade-${UUID.randomUUID()}.db"
        val todo = """{"type":"待办","title":"车站","date":"2031-01-02","time":"11:30","pinLeadMinutes":15}"""
        helper.createDatabase(name, 1).use { db ->
            db.execSQL("""INSERT INTO history VALUES
                ('active','取餐','B317',NULL,'B317','{}','cart,qr','img.png',202,NULL,99999999,0,'SCREENSHOT','tag'),
                ('archive','快递','124',NULL,'124','{}',NULL,NULL,102,NULL,99999999,1,'IMAGE_PICK',''),
                ('note','notes','记事',NULL,'记事','{}',NULL,NULL,103,NULL,99999999,0,'MANUAL',''),
                ('later','待办','车站',NULL,'车站',?,NULL,NULL,104,7200000,99999999,0,'SCREENSHOT','')""", arrayOf(todo))
            db.execSQL("INSERT INTO dedup VALUES ('a',2130,'active',202),('b',2131,'later',104)")
        }
        val db = Room.databaseBuilder(instrumentation.targetContext, YankDatabase::class.java, name)
            .addMigrations(YankDatabase.MIGRATION_1_2).build()
        try {
            val dao = db.historyDao()
            val active = requireNotNull(dao.getById("active"))
            assertThat(active.notificationId).isEqualTo(2130)
            assertThat(active.pinAt).isEqualTo(202L)
            assertThat(active.tags).isEqualTo("tag")
            assertThat(active.zxingPayloads).isEqualTo("cart,qr")
            assertThat(active.screenshotPath).isEqualTo("img.png")
            assertThat(dao.getById("archive")?.archived).isTrue()
            assertThat(dao.getById("note")?.pinAt).isNull()
            assertThat(dao.getById("later")?.pinAt).isEqualTo(6_300_000L)
            assertThat(dao.getById("later")?.rawJson).isEqualTo(todo)
            assertThat(dao.observeReminders().first().map { it.id }).containsExactly("active", "later")
        } finally {
            db.close()
        }
    }
}
