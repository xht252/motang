package io.github.xht252.motang.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 端侧模型档位。设备档位与模型要求档位使用同一枚举，便于直接比较。 */
enum class ModelTier(val rank: Int, val label: String) {
    Lite(0, "轻量"),
    Balanced(1, "均衡"),
    Full(2, "完整"),
    ;

    companion object {
        fun fromName(value: String?): ModelTier =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: Balanced
    }
}

/**
 * 模型目录条目。
 *
 * 所有可变信息（下载地址、体积、校验和、档位）都在
 * `assets/model_catalog.json` 里，代码不写死机型或模型白名单。
 */
data class ModelEntry(
    val id: String,
    val displayName: String,
    val family: String,
    val params: String,
    val quant: String,
    val fileName: String,
    /** 上游仓库（用于展示与排查，不参与下载逻辑）。 */
    val repo: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val minRamMb: Long,
    val tier: ModelTier,
    val legacy: Boolean,
    val note: String,
)

/** 运行时探测结果。 */
data class DeviceProfile(
    val totalRamMb: Long,
    val socModel: String,
    val benchmarkMs: Long,
    val tier: ModelTier,
    val emulator: Boolean,
) {
    /** 厂商标称内存（7.7 GB 归到 8 GB，2.1 GB 归到 2 GB），用于和 minRamMb 比较。 */
    val nominalRamMb: Long get() = ((totalRamMb + 512) / 1024) * 1024
}

/** 模型目录（assets/model_catalog.json 的解析结果）。 */
class ModelCatalog(val entries: List<ModelEntry>) {

    fun byId(id: String?): ModelEntry? = entries.firstOrNull { it.id == id }

    fun modelFile(context: Context, entry: ModelEntry): File =
        File(modelsDir(context), entry.fileName)

    companion object {
        fun modelsDir(context: Context): File =
            context.getExternalFilesDir("models") ?: File(context.filesDir, "models")

        fun load(context: Context): ModelCatalog {
            val raw = context.assets.open("model_catalog.json").bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            val root = JSONObject(raw)
            val models = root.optJSONArray("models") ?: JSONArray()
            val entries = buildList {
                for (i in 0 until models.length()) {
                    val o = models.optJSONObject(i) ?: continue
                    add(
                        ModelEntry(
                            id = o.optString("id"),
                            displayName = o.optString("displayName", o.optString("id")),
                            family = o.optString("family"),
                            params = o.optString("params"),
                            quant = o.optString("quant"),
                            fileName = o.optString("fileName"),
                            repo = o.optString("repo"),
                            downloadUrl = o.optString("downloadUrl"),
                            sizeBytes = o.optLong("sizeBytes", 0L),
                            sha256 = o.optString("sha256"),
                            minRamMb = o.optLong("minRamMb", 0L),
                            tier = ModelTier.fromName(o.optString("tier")),
                            legacy = o.optBoolean("legacy", false),
                            note = o.optString("note"),
                        ),
                    )
                }
            }
            return ModelCatalog(entries)
        }
    }
}

/**
 * 模型仓库：档位探测、下载、校验、删除与激活路径解析。
 *
 * 规则约束：
 * - 档位由运行时信号（MemTotal + 首跑微基准；SOC_MODEL 仅记录/识别模拟器）决定，
 *   不出现机型白名单。
 * - 下载走 HTTPS，边下边算 SHA-256，校验通过才改名落盘。
 * - 模型文件不参与备份导出（体积大且可重新下载）。
 */
class ModelRepository(private val context: Context) {

    val catalog: ModelCatalog by lazy { ModelCatalog.load(context) }

    val modelsDir: File get() = ModelCatalog.modelsDir(context)

    fun fileFor(entry: ModelEntry): File = File(modelsDir, entry.fileName)

    fun isInstalled(entry: ModelEntry): Boolean = fileFor(entry).isFile

    fun installedEntries(): List<ModelEntry> = catalog.entries.filter(::isInstalled)

    /** 手动放入目录、但不在目录里的 .gguf 也算可用（兼容早期体验包）。 */
    fun manualModel(): File? =
        modelsDir.listFiles { f -> f.isFile && f.extension.equals("gguf", ignoreCase = true) }
            ?.maxByOrNull { it.lastModified() }

    /**
     * 解析当前应加载的模型路径。
     *
     * 顺序：显式激活且已安装 → 任一已安装目录模型 → 目录外的手动 .gguf。
     */
    fun resolveActivePath(preferredId: String?): String? {
        catalog.byId(preferredId)?.let { entry ->
            val f = fileFor(entry)
            if (f.isFile) return f.absolutePath
        }
        installedEntries().firstOrNull()?.let { return fileFor(it).absolutePath }
        return manualModel()?.absolutePath
    }

    /** 当前实际生效的目录条目（用于 UI 标注“使用中”）。 */
    fun activeEntry(preferredId: String?): ModelEntry? =
        catalog.byId(preferredId)?.takeIf(::isInstalled)
            ?: installedEntries().firstOrNull()

    /**
     * 运行时档位探测。
     *
     * 微基准只在首次运行（无缓存值）时执行；耗时写回 DataStore，
     * 后续启动直接复用，避免每次进设置页都卡一下。
     */
    suspend fun detectProfile(settings: SettingsRepository): DeviceProfile {
        val totalRamMb = totalRamMb()
        val cached = settings.perfScoreMs()
        val benchmarkMs = cached ?: runBenchmark().also { settings.setPerfScoreMs(it) }
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.ifBlank { Build.HARDWARE }
        } else {
            Build.HARDWARE
        }
        val emulator = Build.FINGERPRINT.contains("generic", ignoreCase = true) ||
            Build.FINGERPRINT.contains("emulator", ignoreCase = true) ||
            Build.MODEL.contains("sdk_gphone", ignoreCase = true) ||
            soc.contains("goldfish", ignoreCase = true) ||
            soc.contains("ranchu", ignoreCase = true)

        var tier = when {
            totalRamMb >= 7168 -> ModelTier.Full
            totalRamMb >= 4096 -> ModelTier.Balanced
            else -> ModelTier.Lite
        }
        // 微基准只做降档，不做升档：内存是硬门槛，算力只影响体验。
        if (benchmarkMs > 900 && tier == ModelTier.Full) tier = ModelTier.Balanced
        if (benchmarkMs > 1800 && tier == ModelTier.Balanced) tier = ModelTier.Lite

        return DeviceProfile(
            totalRamMb = totalRamMb,
            socModel = soc,
            benchmarkMs = benchmarkMs,
            tier = tier,
            emulator = emulator,
        )
    }

    /**
     * 推荐模型：设备档位内要求最高的非 legacy 条目；
     * 同档优先可下载的，再按内存要求取高。
     */
    fun recommend(profile: DeviceProfile): ModelEntry? =
        catalog.entries
            .filter {
                !it.legacy &&
                    it.tier.rank <= profile.tier.rank &&
                    it.minRamMb <= profile.nominalRamMb
            }
            .sortedWith(
                compareByDescending<ModelEntry> { it.tier.rank }
                    .thenByDescending { it.downloadUrl.isNotBlank() }
                    .thenByDescending { it.minRamMb },
            )
            .firstOrNull()

    /**
     * 下载并安装模型（支持断点续传）。
     *
     * `.part` 文件保留已下载字节；重启后发送 `Range` 续传。
     * 服务端不支持 Range（返回 200）时自动从头下载。
     * 只有 SHA-256 校验失败才删除 `.part`，网络中断会保留以便下次继续。
     *
     * @param onProgress 已下载字节 / 总字节（总字节未知时为 0）
     */
    suspend fun download(
        entry: ModelEntry,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        require(entry.downloadUrl.isNotBlank()) {
            "该模型未配置下载地址，请手动放入 ${modelsDir.absolutePath}"
        }
        modelsDir.mkdirs()

        val target = fileFor(entry)
        val part = File(modelsDir, "${target.name}.part")
        var existing = if (part.isFile) part.length() else 0L

        if (entry.sizeBytes > 0 &&
            modelsDir.usableSpace < (entry.sizeBytes - existing) + 64L * 1024 * 1024
        ) {
            error("存储空间不足，至少还需要 ${(entry.sizeBytes - existing) / 1024 / 1024} MB")
        }

        var connection = openConnection(entry, existing)
        var code = connection.responseCode
        // Range 越界（本地 .part 比远端文件还大）→ 删除后从头下。
        if (existing > 0 && code == 416) {
            connection.disconnect()
            part.delete()
            existing = 0L
            connection = openConnection(entry, 0)
            code = connection.responseCode
        }
        // 服务端忽略 Range：清空本地部分，从头写入。
        if (code == HttpURLConnection.HTTP_OK && existing > 0) {
            part.delete()
            existing = 0L
        }
        if (code != HttpURLConnection.HTTP_OK &&
            code != HttpURLConnection.HTTP_PARTIAL
        ) {
            connection.disconnect()
            error("下载失败：HTTP $code")
        }

        try {
            val contentLength = connection.contentLengthLong
            val total = if (code == HttpURLConnection.HTTP_PARTIAL) {
                if (contentLength > 0) existing + contentLength else 0L
            } else {
                contentLength
            }.takeIf { it > 0 } ?: entry.sizeBytes

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            if (existing > 0) {
                onProgress(existing, total)
                part.inputStream().use { input ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                        downloaded += read
                    }
                }
            }

            connection.inputStream.use { input ->
                FileOutputStream(part, existing > 0).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var lastReport = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastReport >= 250) {
                            lastReport = now
                            onProgress(downloaded, total)
                        }
                    }
                    output.fd.sync()
                    onProgress(downloaded, total)
                }
            }

            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (entry.sha256.isNotBlank() && !actual.equals(entry.sha256, ignoreCase = true)) {
                part.delete()
                error("校验失败：SHA-256 不匹配，已删除下载文件")
            }
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            target
        } finally {
            connection.disconnect()
        }
    }

    /**
     * 打开下载连接，并手动跟随重定向。
     *
     * ModelScope 的 `resolve/master` 会 302 到 CDN；HttpURLConnection 自动跟随时
     * 可能丢失 `Range`，导致续传退化为重下。这里自己跟 3xx 并保留 Range。
     */
    private fun openConnection(entry: ModelEntry, offset: Long): HttpURLConnection {
        var url = URL(entry.downloadUrl)
        var hops = 0
        while (true) {
            val connection = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 60_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "motang-android")
                setRequestProperty("Accept", "application/octet-stream")
                if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
            }
            val code = connection.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || ++hops > 5) {
                    error("下载重定向异常（HTTP $code）")
                }
                url = URL(url, location)
                continue
            }
            return connection
        }
    }

    fun delete(entry: ModelEntry): Boolean {
        File(modelsDir, "${entry.fileName}.part").delete()
        return fileFor(entry).delete()
    }

    private fun totalRamMb(): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.totalMem / 1024 / 1024
    }

    /** 固定工作量的浮点循环，作为相对算力信号（约几十到数百毫秒）。 */
    private suspend fun runBenchmark(): Long = withContext(Dispatchers.Default) {
        val start = System.nanoTime()
        var x = 1.0f
        var i = 0
        while (i < 48_000_000) {
            x = x * 1.0000001f + 0.0000001f
            if (x > 1_000_000f) x = 1.0f
            i++
        }
        // 防止 JIT 把循环优化掉：结果参与一次可见分支。
        val consumed = if (x == 0f) 1 else 0
        ((System.nanoTime() - start) / 1_000_000) + consumed
    }
}
