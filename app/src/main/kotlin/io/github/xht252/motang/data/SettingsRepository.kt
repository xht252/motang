package io.github.xht252.motang.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.appDataStore by preferencesDataStore(name = "motang_settings")

/**
 * 阅读字号档位。
 *
 * 采用档位而非连续滑杆：诗文排版对行高/列宽敏感，离散档位能保证
 * 竖排与横排都不出现半行截断，也便于无障碍测试覆盖。
 */
enum class FontScale(val label: String, val multiplier: Float) {
    Small("小", 0.90f),
    Normal("标准", 1.00f),
    Large("大", 1.15f),
    XLarge("特大", 1.30f),
    ;

    companion object {
        fun fromName(value: String?): FontScale =
            entries.firstOrNull { it.name == value } ?: Normal
    }
}

/** 未结算的背诵会话（进程被杀后用于安全结算）。 */
data class OngoingSession(
    val poemId: String,
    val title: String,
    val author: String,
    val activeMs: Long,
    val startedAt: Long,
)

/** 提醒设置。 */
data class ReminderSettings(
    val enabled: Boolean = false,
    /** 24 小时制 */
    val hour: Int = 20,
    val minute: Int = 0,
)

/**
 * 可迁移的偏好项。
 *
 * 统一序列化为「键 + 类型 + 字符串值」，导入时按类型解析；
 * 避免 JSON 数字在 Int/Long 之间来回转换出错。
 */
data class PreferenceSnapshot(
    val key: String,
    val type: String,
    val value: String,
)

/**
 * 应用偏好（DataStore）。
 *
 * M3 起包含提醒设置与打卡/连续天数；M5 的模型档位会加在这里。
 * 打卡用「日期字符串 + 连续天数」而不是 Room：M3 只需按天判定，
 * M4 引入 Room 后再迁移到会话表。
 */
class SettingsRepository(private val context: Context) {

    val fontScale: Flow<FontScale> = context.appDataStore.data
        .map { prefs -> FontScale.fromName(prefs[KEY_FONT_SCALE]) }

    val reminder: Flow<ReminderSettings> = context.appDataStore.data.map { prefs ->
        ReminderSettings(
            enabled = prefs[KEY_REMINDER_ENABLED] ?: false,
            hour = prefs[KEY_REMINDER_HOUR] ?: 20,
            minute = prefs[KEY_REMINDER_MINUTE] ?: 0,
        )
    }

    /** 最近一次打卡日期（ISO），未打卡为 null。 */
    val lastCheckIn: Flow<String?> = context.appDataStore.data
        .map { it[KEY_LAST_CHECK_IN] }

    val streak: Flow<Int> = context.appDataStore.data
        .map { it[KEY_STREAK] ?: 0 }

    /** 当前激活的模型 id（目录内条目）。未设置时由 ModelRepository 回退选择。 */
    val modelId: Flow<String?> = context.appDataStore.data
        .map { prefs -> prefs[KEY_MODEL_ID]?.takeIf { it.isNotBlank() } }

    /** 首跑微基准耗时（毫秒）；null 表示尚未测量。 */
    val perfScoreMsFlow: Flow<Long?> = context.appDataStore.data
        .map { it[KEY_PERF_SCORE_MS] }

    /** 最近检索词（最多 8 条，换行分隔）。 */
    val recentQueries: Flow<List<String>> = context.appDataStore.data.map { prefs ->
        prefs[KEY_RECENT_QUERIES].orEmpty()
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
    }

    suspend fun addRecentQuery(query: String) {
        val value = query.trim()
        if (value.isEmpty()) return
        context.appDataStore.edit { prefs ->
            val current = prefs[KEY_RECENT_QUERIES].orEmpty()
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()
            val next = (listOf(value) + current.filterNot { it.equals(value, ignoreCase = true) })
                .take(8)
            prefs[KEY_RECENT_QUERIES] = next.joinToString("\n")
        }
    }

    suspend fun clearRecentQueries() {
        context.appDataStore.edit { prefs -> prefs.remove(KEY_RECENT_QUERIES) }
    }

    /** 手动档位覆盖；null = 自动探测。 */
    val tierOverride: Flow<ModelTier?> = context.appDataStore.data.map { prefs ->
        prefs[KEY_TIER_OVERRIDE]?.let { name ->
            ModelTier.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
        }
    }

    suspend fun modelIdNow(): String? = modelId.first()

    suspend fun tierOverrideNow(): ModelTier? = tierOverride.first()

    suspend fun setTierOverride(tier: ModelTier?) {
        context.appDataStore.edit { prefs ->
            if (tier == null) prefs.remove(KEY_TIER_OVERRIDE) else prefs[KEY_TIER_OVERRIDE] = tier.name
        }
    }

    suspend fun setModelId(id: String?) {
        context.appDataStore.edit { prefs ->
            if (id.isNullOrBlank()) prefs.remove(KEY_MODEL_ID) else prefs[KEY_MODEL_ID] = id
        }
    }

    suspend fun perfScoreMs(): Long? = perfScoreMsFlow.first()

    suspend fun setPerfScoreMs(ms: Long) {
        context.appDataStore.edit { prefs -> prefs[KEY_PERF_SCORE_MS] = ms }
    }

    suspend fun setFontScale(scale: FontScale) {
        context.appDataStore.edit { prefs -> prefs[KEY_FONT_SCALE] = scale.name }
    }

    suspend fun setReminder(settings: ReminderSettings) {
        context.appDataStore.edit { prefs ->
            prefs[KEY_REMINDER_ENABLED] = settings.enabled
            prefs[KEY_REMINDER_HOUR] = settings.hour
            prefs[KEY_REMINDER_MINUTE] = settings.minute
        }
    }

    suspend fun reminderNow(): ReminderSettings = reminder.first()

    // ---- 未结算会话（M4：杀进程后可安全结算） ----

    suspend fun saveOngoing(session: OngoingSession) {
        context.appDataStore.edit { prefs ->
            prefs[KEY_ONGOING_ID] = session.poemId
            prefs[KEY_ONGOING_TITLE] = session.title
            prefs[KEY_ONGOING_AUTHOR] = session.author
            prefs[KEY_ONGOING_MS] = session.activeMs
            prefs[KEY_ONGOING_START] = session.startedAt
        }
    }

    suspend fun loadOngoing(): OngoingSession? {
        val prefs = context.appDataStore.data.first()
        val id = prefs[KEY_ONGOING_ID] ?: return null
        return OngoingSession(
            poemId = id,
            title = prefs[KEY_ONGOING_TITLE] ?: "",
            author = prefs[KEY_ONGOING_AUTHOR] ?: "",
            activeMs = prefs[KEY_ONGOING_MS] ?: 0L,
            startedAt = prefs[KEY_ONGOING_START] ?: 0L,
        )
    }

    suspend fun clearOngoing() {
        context.appDataStore.edit { prefs ->
            prefs.remove(KEY_ONGOING_ID)
            prefs.remove(KEY_ONGOING_TITLE)
            prefs.remove(KEY_ONGOING_AUTHOR)
            prefs.remove(KEY_ONGOING_MS)
            prefs.remove(KEY_ONGOING_START)
        }
    }

    /**
     * 记录今日打卡并更新连续天数。
     *
     * 规则：
     * - 今天已打卡 → 不变；
     * - 昨天打过 → streak + 1；
     * - 更早或从未 → 从 1 重新开始（断签清零）。
     *
     * @return 更新后的连续天数
     */
    suspend fun checkInToday(today: LocalDate = LocalDate.now()): Int {
        var result = 0
        context.appDataStore.edit { prefs ->
            val last = prefs[KEY_LAST_CHECK_IN]
            val current = prefs[KEY_STREAK] ?: 0
            result = when {
                last == today.toString() -> current.coerceAtLeast(1)
                last == today.minusDays(1).toString() -> current + 1
                else -> 1
            }
            prefs[KEY_LAST_CHECK_IN] = today.toString()
            prefs[KEY_STREAK] = result
        }
        return result
    }

    /** 今日是否已打卡。 */
    suspend fun checkedInToday(today: LocalDate = LocalDate.now()): Boolean =
        lastCheckIn.first() == today.toString()

    // ---- 备份导出 / 导入（M6） ----

    /**
     * 导出可迁移偏好。
     *
     * 不包含 `ongoing_*`：那是「进程被杀后待结算」的临时状态，
     * 跨设备恢复会造成会话重复计时。
     */
    suspend fun snapshotPreferences(): List<PreferenceSnapshot> {
        val prefs = context.appDataStore.data.first()
        return buildList {
            prefs[KEY_FONT_SCALE]?.let {
                add(PreferenceSnapshot("font_scale", "string", it))
            }
            prefs[KEY_REMINDER_ENABLED]?.let {
                add(PreferenceSnapshot("reminder_enabled", "boolean", it.toString()))
            }
            prefs[KEY_REMINDER_HOUR]?.let {
                add(PreferenceSnapshot("reminder_hour", "int", it.toString()))
            }
            prefs[KEY_REMINDER_MINUTE]?.let {
                add(PreferenceSnapshot("reminder_minute", "int", it.toString()))
            }
            prefs[KEY_LAST_CHECK_IN]?.let {
                add(PreferenceSnapshot("last_check_in", "string", it))
            }
            prefs[KEY_STREAK]?.let {
                add(PreferenceSnapshot("streak", "int", it.toString()))
            }
            prefs[KEY_MODEL_ID]?.let {
                add(PreferenceSnapshot("model_id", "string", it))
            }
            prefs[KEY_PERF_SCORE_MS]?.let {
                add(PreferenceSnapshot("perf_score_ms", "long", it.toString()))
            }
            prefs[KEY_TIER_OVERRIDE]?.let {
                add(PreferenceSnapshot("tier_override", "string", it))
            }
            prefs[KEY_RECENT_QUERIES]?.let {
                add(PreferenceSnapshot("recent_queries", "string", it))
            }
        }
    }

    /**
     * 导入偏好。先清空可迁移键再按备份写入，避免旧值残留。
     * 非法的类型/值直接跳过，不阻断整体恢复。
     */
    suspend fun restorePreferences(items: List<PreferenceSnapshot>) {
        context.appDataStore.edit { prefs ->
            prefs.remove(KEY_FONT_SCALE)
            prefs.remove(KEY_REMINDER_ENABLED)
            prefs.remove(KEY_REMINDER_HOUR)
            prefs.remove(KEY_REMINDER_MINUTE)
            prefs.remove(KEY_LAST_CHECK_IN)
            prefs.remove(KEY_STREAK)
            prefs.remove(KEY_MODEL_ID)
            prefs.remove(KEY_PERF_SCORE_MS)
            prefs.remove(KEY_TIER_OVERRIDE)
            prefs.remove(KEY_RECENT_QUERIES)

            items.forEach { item ->
                when (item.key) {
                    "font_scale" ->
                        if (item.type == "string") prefs[KEY_FONT_SCALE] = item.value
                    "reminder_enabled" ->
                        if (item.type == "boolean") {
                            item.value.toBooleanStrictOrNull()?.let {
                                prefs[KEY_REMINDER_ENABLED] = it
                            }
                        }
                    "reminder_hour" ->
                        if (item.type == "int") {
                            item.value.toIntOrNull()?.let { prefs[KEY_REMINDER_HOUR] = it }
                        }
                    "reminder_minute" ->
                        if (item.type == "int") {
                            item.value.toIntOrNull()?.let { prefs[KEY_REMINDER_MINUTE] = it }
                        }
                    "last_check_in" ->
                        if (item.type == "string") prefs[KEY_LAST_CHECK_IN] = item.value
                    "streak" ->
                        if (item.type == "int") {
                            item.value.toIntOrNull()?.let { prefs[KEY_STREAK] = it }
                        }
                    "model_id" ->
                        if (item.type == "string") prefs[KEY_MODEL_ID] = item.value
                    "perf_score_ms" ->
                        if (item.type == "long") {
                            item.value.toLongOrNull()?.let { prefs[KEY_PERF_SCORE_MS] = it }
                        }
                    "tier_override" ->
                        if (item.type == "string") prefs[KEY_TIER_OVERRIDE] = item.value
                    "recent_queries" ->
                        if (item.type == "string") prefs[KEY_RECENT_QUERIES] = item.value
                }
            }
        }
    }

    private companion object {
        val KEY_FONT_SCALE = stringPreferencesKey("font_scale")
        val KEY_REMINDER_ENABLED = booleanPreferencesKey("reminder_enabled")
        val KEY_REMINDER_HOUR = intPreferencesKey("reminder_hour")
        val KEY_REMINDER_MINUTE = intPreferencesKey("reminder_minute")
        val KEY_LAST_CHECK_IN = stringPreferencesKey("last_check_in")
        val KEY_STREAK = intPreferencesKey("streak")
        val KEY_ONGOING_ID = stringPreferencesKey("ongoing_id")
        val KEY_ONGOING_TITLE = stringPreferencesKey("ongoing_title")
        val KEY_ONGOING_AUTHOR = stringPreferencesKey("ongoing_author")
        val KEY_ONGOING_MS = longPreferencesKey("ongoing_ms")
        val KEY_ONGOING_START = longPreferencesKey("ongoing_start")
        val KEY_MODEL_ID = stringPreferencesKey("model_id")
        val KEY_PERF_SCORE_MS = longPreferencesKey("perf_score_ms")
        val KEY_TIER_OVERRIDE = stringPreferencesKey("tier_override")
        val KEY_RECENT_QUERIES = stringPreferencesKey("recent_queries")
    }
}
