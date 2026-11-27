package io.github.xht252.motang.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * 背诵会话。
 *
 * 时长口径统一为 [activeMs]（不含暂停与后台），全 App 一致。
 * [day] 存 ISO 日期（yyyy-MM-dd），便于按天聚合且不受时区换算影响
 * （记录时已按本地时区归日）。
 */
@Entity(tableName = "study_session")
data class StudySession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val poemId: String,
    /** 冗余存储，避免统计页再回查语料。 */
    val title: String,
    val author: String,
    val startedAt: Long,
    val endedAt: Long,
    val activeMs: Long,
    /** 本次会话是否标记为「已背会」。 */
    val mastered: Boolean,
    val day: String,
)

/** 某一天的聚合结果。 */
data class DayStat(
    val day: String,
    val activeMs: Long,
    val sessions: Int,
    val poems: Int,
)

/** 作者分布。 */
data class AuthorStat(val author: String, val count: Int)

@Dao
interface StudyDao {

    @Insert
    suspend fun insert(session: StudySession): Long

    /** 迁移导出用：全表按 id 排序，保证导出文件可复现。 */
    @Query("SELECT * FROM study_session ORDER BY id")
    suspend fun allSessions(): List<StudySession>

    /** 迁移导入用；id 传 0 让 Room 自动分配。 */
    @Insert
    suspend fun insertAll(sessions: List<StudySession>): List<Long>

    @Query("SELECT * FROM study_session ORDER BY startedAt DESC LIMIT 1")
    suspend fun latest(): StudySession?

    @Query(
        """
        SELECT day,
               SUM(activeMs) AS activeMs,
               COUNT(*) AS sessions,
               COUNT(DISTINCT poemId) AS poems
        FROM study_session
        WHERE day >= :fromDay
        GROUP BY day
        ORDER BY day
        """,
    )
    suspend fun dailyStats(fromDay: String): List<DayStat>

    @Query(
        """
        SELECT SUM(activeMs) FROM study_session WHERE day = :day
        """,
    )
    suspend fun totalMsOn(day: String): Long?

    @Query("SELECT COUNT(DISTINCT poemId) FROM study_session WHERE day = :day")
    suspend fun poemCountOn(day: String): Int

    @Query(
        """
        SELECT COUNT(DISTINCT day) FROM study_session WHERE day BETWEEN :fromDay AND :toDay
        """,
    )
    suspend fun activeDays(fromDay: String, toDay: String): Int

    @Query("SELECT * FROM study_session WHERE mastered = 1 ORDER BY startedAt DESC")
    fun masteredSessions(): Flow<List<StudySession>>

    @Query("UPDATE study_session SET mastered = 1 WHERE poemId = :poemId")
    suspend fun markMastered(poemId: String)

    /** 取消「已背会」标记（保留会话记录）。 */
    @Query("UPDATE study_session SET mastered = 0 WHERE poemId = :poemId")
    suspend fun unmarkMastered(poemId: String)

    /** 删除单条会话记录（已背会管理页）。 */
    @Query("DELETE FROM study_session WHERE id = :id")
    suspend fun deleteSession(id: Long)

    @Query("SELECT SUM(activeMs) FROM study_session")
    suspend fun totalMsAll(): Long?

    @Query("SELECT COUNT(DISTINCT poemId) FROM study_session")
    suspend fun totalPoemsAll(): Int

    @Query("SELECT COUNT(DISTINCT poemId) FROM study_session WHERE mastered = 1")
    suspend fun masteredCount(): Int

    @Query("SELECT COUNT(DISTINCT poemId) FROM study_session WHERE mastered = 1 AND day = :day")
    suspend fun masteredCountOn(day: String): Int

    /** 本月作者分布：需要 join 语料，M4 先用 poemId 占位统计次数。 */
    @Query(
        """
        SELECT author, COUNT(*) AS count FROM study_session
        WHERE day BETWEEN :fromDay AND :toDay
        GROUP BY author ORDER BY count DESC LIMIT 10
        """,
    )
    suspend fun topAuthors(fromDay: String, toDay: String): List<AuthorStat>

    @Query("DELETE FROM study_session")
    suspend fun clear()
}

/**
 * 端侧 LLM 解释缓存。
 *
 * 缓存键 = sha256(poem_id + prompt_ver + model_id)：
 * 换 prompt 或换模型会自动失效，避免读到过期解释。
 */
@Entity(tableName = "explanation")
data class ExplanationEntity(
    @PrimaryKey val cacheKey: String,
    val poemId: String,
    val modelId: String,
    val promptVer: Int,
    /** 完整解析文本（当前为逐句合并的纯文本）。 */
    val content: String,
    val createdAt: Long,
)

@Dao
interface ExplanationDao {
    @Query("SELECT content FROM explanation WHERE cacheKey = :key")
    suspend fun get(key: String): String?

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun put(entity: ExplanationEntity)

    @Query("SELECT * FROM explanation ORDER BY createdAt")
    suspend fun all(): List<ExplanationEntity>

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun putAll(entities: List<ExplanationEntity>)

    @Query("DELETE FROM explanation")
    suspend fun clear()
}

@Database(
    entities = [StudySession::class, ExplanationEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class MotangDatabase : RoomDatabase() {
    abstract fun studyDao(): StudyDao
    abstract fun explanationDao(): ExplanationDao

    companion object {
        /** 备份格式里的数据库版本；改 Room schema 时必须同步提升。 */
        const val SCHEMA_VERSION = 3

        @Volatile
        private var instance: MotangDatabase? = null

        fun get(context: Context): MotangDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                MotangDatabase::class.java,
                "motang.db",
            ).fallbackToDestructiveMigration(dropAllTables = true).build().also { instance = it }
        }
    }
}

/**
 * 统计仓库。
 *
 * 所有查询在 Room 的 IO 线程执行（Room 的 suspend 查询自带调度），
 * 调用方仍需在协程中调用。
 */
class StudyRepository(context: Context) {

    private val dao = MotangDatabase.get(context).studyDao()

    /** 标记为已背会。 */
    suspend fun markMastered(poemId: String) = dao.markMastered(poemId)

    suspend fun unmarkMastered(poemId: String) = dao.unmarkMastered(poemId)

    suspend fun deleteSession(id: Long) = dao.deleteSession(id)

    suspend fun masteredCount(): Int = dao.masteredCount()

    suspend fun masteredCountOn(day: LocalDate = LocalDate.now()): Int =
        dao.masteredCountOn(day.toString())

    suspend fun record(
        poemId: String,
        title: String,
        author: String,
        startedAt: Long,
        endedAt: Long,
        activeMs: Long,
        mastered: Boolean,
        day: LocalDate = LocalDate.now(),
    ): Long = dao.insert(
        StudySession(
            poemId = poemId,
            title = title,
            author = author,
            startedAt = startedAt,
            endedAt = endedAt,
            activeMs = activeMs,
            mastered = mastered,
            day = day.toString(),
        ),
    )

    /** 最近 7 天（含今天）的按日聚合，缺失日期补 0。 */
    suspend fun last7Days(today: LocalDate = LocalDate.now()): List<DayStat> {
        val from = today.minusDays(6)
        val rows = dao.dailyStats(from.toString()).associateBy { it.day }
        return (0..6).map { offset ->
            val day = from.plusDays(offset.toLong()).toString()
            rows[day] ?: DayStat(day = day, activeMs = 0, sessions = 0, poems = 0)
        }
    }

    suspend fun todayMs(today: LocalDate = LocalDate.now()): Long =
        dao.totalMsOn(today.toString()) ?: 0

    suspend fun todayPoems(today: LocalDate = LocalDate.now()): Int =
        dao.poemCountOn(today.toString())

    suspend fun activeDaysThisMonth(today: LocalDate = LocalDate.now()): Int {
        val from = today.withDayOfMonth(1)
        return dao.activeDays(from.toString(), today.toString())
    }

    suspend fun hasSessionToday(today: LocalDate = LocalDate.now()): Boolean =
        todayPoems(today) > 0 || (dao.totalMsOn(today.toString()) ?: 0) > 0

    fun masteredSessions(): Flow<List<StudySession>> = dao.masteredSessions()

    /** 一次性读取已背会列表（导出 PDF 用）。 */
    suspend fun masteredSessionsOnce(): List<StudySession> =
        dao.masteredSessions().first()

    suspend fun totalMsAll(): Long = dao.totalMsAll() ?: 0

    suspend fun totalPoemsAll(): Int = dao.totalPoemsAll()

    /** 本月按日聚合（用于热力图）。 */
    suspend fun monthDays(today: LocalDate = LocalDate.now()): List<DayStat> {
        val from = today.withDayOfMonth(1)
        return dao.dailyStats(from.toString())
    }

    suspend fun topAuthorsThisMonth(today: LocalDate = LocalDate.now()): List<AuthorStat> {
        val from = today.withDayOfMonth(1)
        return dao.topAuthors(from.toString(), today.toString())
    }
}

/**
 * 解释缓存仓库。
 *
 * 键由 [cacheKey] 统一生成，保证「换 prompt 版本 / 换模型」自动失效。
 */
class ExplanationRepository(context: Context) {

    private val dao = MotangDatabase.get(context).explanationDao()

    suspend fun get(poemId: String, promptVer: Int, modelId: String): String? =
        dao.get(cacheKey(poemId, promptVer, modelId))

    suspend fun put(poemId: String, promptVer: Int, modelId: String, content: String) {
        dao.put(
            ExplanationEntity(
                cacheKey = cacheKey(poemId, promptVer, modelId),
                poemId = poemId,
                modelId = modelId,
                promptVer = promptVer,
                content = content,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun clear() = dao.clear()

    companion object {
        /** sha256(poemId + promptVer + modelId) 的十六进制。 */
        fun cacheKey(poemId: String, promptVer: Int, modelId: String): String {
            val raw = "$poemId|$promptVer|$modelId"
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}