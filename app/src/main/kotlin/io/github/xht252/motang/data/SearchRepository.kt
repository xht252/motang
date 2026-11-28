package io.github.xht252.motang.data

import android.content.Context
import io.github.xht252.motang.core.BuildStats
import io.github.xht252.motang.core.Hit
import io.github.xht252.motang.core.Page
import io.github.xht252.motang.core.PoemView
import io.github.xht252.motang.core.buildIndex
import io.github.xht252.motang.core.getPoem as ffiGetPoem
import io.github.xht252.motang.core.listAuthors
import io.github.xht252.motang.core.openIndex as ffiOpenIndex
import io.github.xht252.motang.core.search
import io.github.xht252.motang.core.searchByAuthor as ffiSearchByAuthor
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 检索数据层。
 *
 * 纪律：所有 ffi 调用都在 [Dispatchers.IO] 执行——主线程禁止调用 ffi 与磁盘 IO
 * （见 .kilo/rules/project.md）。
 */
class SearchRepository(private val context: Context) {

    private val corpusDir = File(context.filesDir, "corpus")

    /** 语料压缩包在 filesDir 的落点。assets 里的 zst 无法直接给 Rust 当文件路径用。 */
    val corpusFile: File get() = File(corpusDir, CORPUS_ASSET)

    val authorsFile: File get() = File(corpusDir, AUTHORS_ASSET)

    /** tantivy 索引目录。 */
    val indexDir: File get() = File(context.filesDir, "index")

    /** 索引是否已就绪（目录内有 meta.json 即视为已建）。 */
    fun hasIndex(): Boolean = File(indexDir, "meta.json").isFile

    /**
     * 把 assets 里的语料解出到 filesDir。
     *
     * 只在需要时执行；已存在且大小一致就跳过，避免每次启动都拷贝 15MB。
     */
    suspend fun ensureCorpus(onProgress: (String) -> Unit = {}) = withContext(Dispatchers.IO) {
        corpusDir.mkdirs()

        // 不能用 assets.openFd() 取长度：APK 里的 assets 默认是压缩的，
        // openFd 会抛 FileNotFoundException("probably compressed")。
        // 改用「应用版本 + 资源名」标记文件判断是否需要重新展开。
        val marker = File(corpusDir, ".asset_version")
        val expected = "${appVersionCode()}:${CORPUS_ASSET}"
        val upToDate = marker.isFile &&
            marker.readText() == expected &&
            corpusFile.isFile &&
            authorsFile.isFile

        if (upToDate) return@withContext

        onProgress("正在展开语料 $CORPUS_ASSET")
        copyAsset(CORPUS_ASSET, corpusFile)
        copyAsset(AUTHORS_ASSET, authorsFile)
        marker.writeText(expected)
    }

    private fun appVersionCode(): Long = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    } catch (error: Exception) {
        // 取不到版本号时退化为「总是重新展开」，正确性优先于启动开销。
        0L
    }

    private fun copyAsset(assetName: String, dest: File) {
        context.assets.open(assetName).use { input ->
            dest.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
        }
    }

    suspend fun openIndex(): Unit = withContext(Dispatchers.IO) {
        ffiOpenIndex(corpusFile.absolutePath, indexDir.absolutePath)
    }

    suspend fun buildIndex(): BuildStats = withContext(Dispatchers.IO) {
        buildIndex(corpusFile.absolutePath, indexDir.absolutePath)
    }

    suspend fun search(query: String, page: Int, pageSize: Int): Page = withContext(Dispatchers.IO) {
        search(query, page.toUInt(), pageSize.toUInt())
    }

    /** Rust 侧按作者过滤；中文姓名或作者拼音。 */
    suspend fun searchByAuthor(
        author: String,
        page: Int,
        pageSize: Int,
    ): Page = withContext(Dispatchers.IO) {
        ffiSearchByAuthor(author, page.toUInt(), pageSize.toUInt())
    }

    /** 随机抽一首（每日打卡）。 */
    suspend fun randomPoem(): PoemView? = withContext(Dispatchers.IO) {
        io.github.xht252.motang.core.randomPoem(corpusFile.absolutePath)
    }

    suspend fun getPoem(id: String): PoemView? = withContext(Dispatchers.IO) {
        ffiGetPoem(corpusFile.absolutePath, id)
    }

    suspend fun listAuthors(prefix: String, limit: Int): List<String> = withContext(Dispatchers.IO) {
        listAuthors(corpusDir.absolutePath, prefix, limit.toUInt())
    }

    private companion object {
        const val CORPUS_ASSET = "poems.jsonl.zst"
        const val AUTHORS_ASSET = "poems.authors.json"
    }
}

/** 供 UI 使用的搜索结果条目（避免把 uniffi 类型直接漏到 Compose 层）。 */
data class SearchHitUi(
    val poemId: String,
    val title: String,
    val author: String,
    val snippet: String,
)

fun Hit.toUi() = SearchHitUi(
    poemId = poemId,
    title = title,
    author = author,
    snippet = snippet,
)
