package io.github.xht252.motang.data

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.room.withTransaction
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 迁移失败时抛出，message 直接用于 UI 提示。 */
class MigrationException(message: String) : Exception(message)

/** 一次导出/导入的摘要。 */
data class MigrationResult(
    val sessions: Int,
    val explanations: Int,
    val preferences: Int,
    val appVersionName: String,
    val createdAt: Long,
)

/**
 * 学习数据导出 / 导入（M6）。
 *
 * 备份内容：Room 两张表 + DataStore 可迁移偏好；
 * 不含模型文件、语料与索引（体积大且可从安装包/目录重建）。
 *
 * 格式（zip）：
 * - `manifest.json`：格式标识、dbVersion、app 版本、条目数量与 SHA-256
 * - `study_session.json` / `explanation.json` / `preferences.json`
 *
 * 导入顺序：先完整校验（格式/版本/校验和/JSON 结构），再在一个 Room 事务里
 * 清表并写入；全部成功后才恢复 DataStore。任何一步失败都不会留下半套数据。
 */
class MigrationRepository(private val context: Context) {

    private val db = MotangDatabase.get(context)
    private val settings = SettingsRepository(context)

    suspend fun export(uri: Uri): MigrationResult = withContext(Dispatchers.IO) {
        val sessions = db.studyDao().allSessions()
        val explanations = db.explanationDao().all()
        val preferences = settings.snapshotPreferences()

        val sessionBytes = sessionsJson(sessions).toByteArray(Charsets.UTF_8)
        val explanationBytes = explanationsJson(explanations).toByteArray(Charsets.UTF_8)
        val preferenceBytes = preferencesJson(preferences).toByteArray(Charsets.UTF_8)

        val payloads = linkedMapOf(
            "study_session.json" to (sessionBytes to sessions.size),
            "explanation.json" to (explanationBytes to explanations.size),
            "preferences.json" to (preferenceBytes to preferences.size),
        )

        val (versionCode, versionName) = appVersion()
        val createdAt = System.currentTimeMillis()
        val entryMeta = JSONObject()
        payloads.forEach { (name, pair) ->
            entryMeta.put(
                name,
                JSONObject()
                    .put("count", pair.second)
                    .put("sha256", sha256(pair.first)),
            )
        }
        val manifest = JSONObject()
            .put("format", FORMAT)
            .put("formatVersion", FORMAT_VERSION)
            .put("dbVersion", MotangDatabase.SCHEMA_VERSION)
            .put("appVersionCode", versionCode)
            .put("appVersionName", versionName)
            .put("createdAt", createdAt)
            .put("entries", entryMeta)

        val manifestBytes = manifest.toString(2).toByteArray(Charsets.UTF_8)

        val output = try {
            context.contentResolver.openOutputStream(uri)
        } catch (e: FileNotFoundException) {
            null
        } ?: throw MigrationException("无法写入所选位置")

        output.use { raw ->
            ZipOutputStream(BufferedOutputStream(raw)).use { zip ->
                writeEntry(zip, "manifest.json", manifestBytes)
                payloads.forEach { (name, pair) -> writeEntry(zip, name, pair.first) }
            }
        }

        MigrationResult(
            sessions = sessions.size,
            explanations = explanations.size,
            preferences = preferences.size,
            appVersionName = versionName,
            createdAt = createdAt,
        )
    }

    suspend fun import(uri: Uri): MigrationResult = withContext(Dispatchers.IO) {
        val entries = readZip(uri)
        val manifestBytes = entries["manifest.json"]
            ?: throw MigrationException("不是墨唐备份：缺少 manifest.json")
        val manifest = runCatching { JSONObject(String(manifestBytes, Charsets.UTF_8)) }
            .getOrElse { throw MigrationException("备份清单损坏") }

        if (manifest.optString("format") != FORMAT) {
            throw MigrationException("不是墨唐备份文件")
        }
        val dbVersion = manifest.optInt("dbVersion", -1)
        if (dbVersion != MotangDatabase.SCHEMA_VERSION) {
            throw MigrationException(
                "备份数据库版本 $dbVersion 与当前 ${MotangDatabase.SCHEMA_VERSION} 不兼容",
            )
        }

        val entryMeta = manifest.optJSONObject("entries")
            ?: throw MigrationException("备份清单缺少条目信息")
        payloads.forEach { name ->
            val meta = entryMeta.optJSONObject(name)
                ?: throw MigrationException("备份缺少 $name")
            val bytes = entries[name] ?: throw MigrationException("备份缺少 $name")
            val expected = meta.optString("sha256")
            if (expected.isNotBlank() && !sha256(bytes).equals(expected, ignoreCase = true)) {
                throw MigrationException("$name 校验和不匹配，备份可能已损坏")
            }
        }

        val sessions = parseSessions(entries.getValue("study_session.json"))
        val explanations = parseExplanations(entries.getValue("explanation.json"))
        val preferences = parsePreferences(entries.getValue("preferences.json"))

        db.withTransaction {
            db.studyDao().clear()
            db.explanationDao().clear()
            if (sessions.isNotEmpty()) {
                db.studyDao().insertAll(sessions.map { it.copy(id = 0) })
            }
            if (explanations.isNotEmpty()) {
                db.explanationDao().putAll(explanations)
            }
        }
        settings.restorePreferences(preferences)

        MigrationResult(
            sessions = sessions.size,
            explanations = explanations.size,
            preferences = preferences.size,
            appVersionName = manifest.optString("appVersionName"),
            createdAt = manifest.optLong("createdAt"),
        )
    }

    // ------------------------------------------------------------------
    // 序列化
    // ------------------------------------------------------------------

    private fun sessionsJson(sessions: List<StudySession>): String {
        val array = JSONArray()
        sessions.forEach { s ->
            array.put(
                JSONObject()
                    .put("poemId", s.poemId)
                    .put("title", s.title)
                    .put("author", s.author)
                    .put("startedAt", s.startedAt)
                    .put("endedAt", s.endedAt)
                    .put("activeMs", s.activeMs)
                    .put("mastered", s.mastered)
                    .put("day", s.day),
            )
        }
        return array.toString()
    }

    private fun explanationsJson(items: List<ExplanationEntity>): String {
        val array = JSONArray()
        items.forEach { e ->
            array.put(
                JSONObject()
                    .put("cacheKey", e.cacheKey)
                    .put("poemId", e.poemId)
                    .put("modelId", e.modelId)
                    .put("promptVer", e.promptVer)
                    .put("content", e.content)
                    .put("createdAt", e.createdAt),
            )
        }
        return array.toString()
    }

    private fun preferencesJson(items: List<PreferenceSnapshot>): String {
        val array = JSONArray()
        items.forEach { p ->
            array.put(
                JSONObject()
                    .put("key", p.key)
                    .put("type", p.type)
                    .put("value", p.value),
            )
        }
        return array.toString()
    }

    private fun parseSessions(bytes: ByteArray): List<StudySession> {
        val array = parseArray("study_session.json", bytes)
        return buildList {
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i)
                    ?: throw MigrationException("study_session.json 第 ${i + 1} 条不是对象")
                val poemId = o.optString("poemId")
                if (poemId.isBlank()) {
                    throw MigrationException("study_session.json 第 ${i + 1} 条缺少 poemId")
                }
                add(
                    StudySession(
                        id = 0,
                        poemId = poemId,
                        title = o.optString("title"),
                        author = o.optString("author"),
                        startedAt = o.optLong("startedAt"),
                        endedAt = o.optLong("endedAt"),
                        activeMs = o.optLong("activeMs"),
                        mastered = o.optBoolean("mastered"),
                        day = o.optString("day"),
                    ),
                )
            }
        }
    }

    private fun parseExplanations(bytes: ByteArray): List<ExplanationEntity> {
        val array = parseArray("explanation.json", bytes)
        return buildList {
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i)
                    ?: throw MigrationException("explanation.json 第 ${i + 1} 条不是对象")
                val key = o.optString("cacheKey")
                if (key.isBlank()) {
                    throw MigrationException("explanation.json 第 ${i + 1} 条缺少 cacheKey")
                }
                add(
                    ExplanationEntity(
                        cacheKey = key,
                        poemId = o.optString("poemId"),
                        modelId = o.optString("modelId"),
                        promptVer = o.optInt("promptVer"),
                        content = o.optString("content"),
                        createdAt = o.optLong("createdAt"),
                    ),
                )
            }
        }
    }

    private fun parsePreferences(bytes: ByteArray): List<PreferenceSnapshot> {
        val array = parseArray("preferences.json", bytes)
        return buildList {
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val key = o.optString("key")
                if (key.isBlank()) continue
                add(
                    PreferenceSnapshot(
                        key = key,
                        type = o.optString("type"),
                        value = o.optString("value"),
                    ),
                )
            }
        }
    }

    private fun parseArray(name: String, bytes: ByteArray): JSONArray =
        runCatching { JSONArray(String(bytes, Charsets.UTF_8)) }
            .getOrElse { throw MigrationException("$name 格式损坏") }

    // ------------------------------------------------------------------
    // zip 读写
    // ------------------------------------------------------------------

    private fun writeEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun readZip(uri: Uri): Map<String, ByteArray> {
        val input = try {
            context.contentResolver.openInputStream(uri)
        } catch (e: FileNotFoundException) {
            null
        } ?: throw MigrationException("无法读取所选文件")

        val out = linkedMapOf<String, ByteArray>()
        var total = 0L
        input.use { raw ->
            ZipInputStream(BufferedInputStream(raw)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory || entry.name !in allowedEntries) {
                        zip.closeEntry()
                        continue
                    }
                    val buffer = ByteArray(64 * 1024)
                    val bytes = ByteArrayOutputStream()
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_TOTAL_BYTES || bytes.size().toLong() > MAX_ENTRY_BYTES) {
                            throw MigrationException("备份文件过大或解压异常")
                        }
                        bytes.write(buffer, 0, read)
                    }
                    out[entry.name] = bytes.toByteArray()
                    zip.closeEntry()
                }
            }
        }
        return out
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private fun appVersion(): Pair<Long, String> {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        return code to (info.versionName ?: "")
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val FORMAT = "motang-backup"
        const val FORMAT_VERSION = 1
        const val MAX_ENTRY_BYTES = 64L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 128L * 1024 * 1024
        val allowedEntries = setOf(
            "manifest.json",
            "study_session.json",
            "explanation.json",
            "preferences.json",
        )
        val payloads = listOf(
            "study_session.json",
            "explanation.json",
            "preferences.json",
        )
    }
}

/** 供 UI 显示备份时间。 */
fun MigrationResult.createdAtText(): String =
    Instant.ofEpochMilli(createdAt).toString()
