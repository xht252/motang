package io.github.xht252.motang.ui.chat

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.xht252.motang.llm.LlmClient
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 单条消息。`raw` 仅用于流式拆分思考段，不落盘。 */
data class ChatMessage(
    val text: String,
    val fromUser: Boolean,
    val raw: String = "",
    /** `<think>` 段内容。 */
    val thinking: String = "",
)

/** 一次会话。 */
data class ChatConversation(
    val id: Long,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val turns: List<ChatMessage>,
)

data class ChatUiState(
    val conversations: List<ChatConversation> = emptyList(),
    val currentId: Long? = null,
    val input: String = "",
    val busy: Boolean = false,
    val keepThink: Boolean = false,
    val loaded: Boolean = false,
) {
    val current: ChatConversation? get() = conversations.firstOrNull { it.id == currentId }
    val turns: List<ChatMessage> get() = current?.turns.orEmpty()
}

/**
 * 对话状态与历史记录。
 *
 * 之前状态放在 ChatScreen 的 `remember` 里，切到「检索/打卡」再回来就清空。
 * 现在由 Activity 级 ViewModel 持有，并用 `files/chat_history.json` 持久化，
 * 支持多会话选择与历史查看；切 tab、旋转、进程重启都不丢。
 */
class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val store = ChatHistoryStore(application)
    private val _ui = MutableStateFlow(ChatUiState())
    val ui = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            val saved = store.load()
            _ui.update {
                it.copy(
                    conversations = saved,
                    currentId = saved.firstOrNull()?.id,
                    loaded = true,
                )
            }
        }
    }

    fun onInputChange(value: String) {
        _ui.update { it.copy(input = value) }
    }

    fun setKeepThink(value: Boolean) {
        _ui.update { it.copy(keepThink = value) }
    }

    fun newConversation() {
        val state = _ui.value
        val empty = state.conversations.firstOrNull { it.turns.isEmpty() }
        if (empty != null) {
            _ui.update { it.copy(currentId = empty.id, input = "") }
            return
        }
        val now = System.currentTimeMillis()
        val conversation = ChatConversation(
            id = now,
            title = "新对话",
            createdAt = now,
            updatedAt = now,
            turns = emptyList(),
        )
        _ui.update {
            it.copy(
                conversations = listOf(conversation) + it.conversations,
                currentId = conversation.id,
                input = "",
            )
        }
        persist()
    }

    fun selectConversation(id: Long) {
        if (_ui.value.conversations.none { it.id == id }) return
        _ui.update { it.copy(currentId = id, input = "") }
    }

    /**
     * 发送问题。推理在 viewModelScope 里执行，切走再回来不会中断/丢文本。
     */
    fun send(llmClient: LlmClient, modelPath: String, question: String) {
        val value = question.trim()
        if (value.isEmpty() || _ui.value.busy) return

        val conversationId = _ui.value.currentId ?: run {
            newConversation()
            _ui.value.currentId ?: return
        }
        _ui.update { state ->
            val updated = state.conversations.map { conversation ->
                if (conversation.id != conversationId) {
                    conversation
                } else {
                    val title = if (conversation.turns.isEmpty()) {
                        value.take(18)
                    } else {
                        conversation.title
                    }
                    conversation.copy(
                        title = title,
                        updatedAt = System.currentTimeMillis(),
                        turns = conversation.turns +
                            ChatMessage(value, fromUser = true) +
                            ChatMessage("", fromUser = false),
                    )
                }
            }
            state.copy(conversations = updated, input = "", busy = modelPath.isNotBlank())
        }

        if (modelPath.isBlank()) {
            setLastText(conversationId, "尚未安装端侧模型，请到「设置 → 模型管理」下载。")
            persist()
            return
        }

        persist()
        viewModelScope.launch {
            runCatching { llmClient.loadModel(modelPath, 4, 2048) }
            val keepThink = _ui.value.keepThink
            runCatching {
                llmClient.generateStream(
                    prompt = buildChatPrompt(value),
                    // 思考模式先消耗一段 tokens；上限给足，避免没有答案。
                    maxTokens = if (keepThink) 768 else 384,
                    temperature = 0.4f,
                    keepThink = keepThink,
                ) { delta ->
                    appendDelta(conversationId, delta)
                }
            }.onFailure {
                setLastText(conversationId, "生成失败：${it.message}")
            }
            finishAnswer(conversationId)
            _ui.update { it.copy(busy = false) }
            persist()
        }
    }

    private fun appendDelta(conversationId: Long, delta: String) {
        _ui.update { state ->
            state.copy(
                conversations = state.conversations.map { conversation ->
                    if (conversation.id != conversationId) {
                        conversation
                    } else {
                        val last = conversation.turns.lastOrNull()
                        if (last == null || last.fromUser) {
                            conversation
                        } else {
                            val raw = last.raw + delta
                            conversation.copy(
                                updatedAt = System.currentTimeMillis(),
                                turns = conversation.turns.dropLast(1) + last.copy(
                                    raw = raw,
                                    text = answerText(raw),
                                    thinking = thinkingText(raw),
                                ),
                            )
                        }
                    }
                },
            )
        }
    }

    private fun setLastText(conversationId: Long, text: String) {
        _ui.update { state ->
            state.copy(
                conversations = state.conversations.map { conversation ->
                    if (conversation.id != conversationId) {
                        conversation
                    } else {
                        val last = conversation.turns.lastOrNull() ?: return@map conversation
                        conversation.copy(
                            turns = conversation.turns.dropLast(1) + last.copy(text = text),
                        )
                    }
                },
            )
        }
    }

    private fun finishAnswer(conversationId: Long) {
        _ui.update { state ->
            state.copy(
                conversations = state.conversations.map { conversation ->
                    if (conversation.id != conversationId) {
                        conversation
                    } else {
                        val last = conversation.turns.lastOrNull() ?: return@map conversation
                        if (last.text.isNotBlank() || last.thinking.isBlank()) {
                            conversation
                        } else {
                            conversation.copy(
                                turns = conversation.turns.dropLast(1) + last.copy(
                                    text = "（思考未结束，未生成最终答案。可关闭「显示思考」后重试。）",
                                ),
                            )
                        }
                    }
                },
            )
        }
    }

    private fun persist() {
        val snapshot = _ui.value.conversations
        viewModelScope.launch { store.save(snapshot) }
    }

    companion object {
        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ChatViewModel(application) as T
            }
    }
}

// ---------------------------------------------------------------------------
// 思考段拆分
// ---------------------------------------------------------------------------

private const val THINK_OPEN = "<think>"
private const val THINK_CLOSE = "</think>"

/** 从原始输出中提取思考段（未闭合时返回已生成部分）。 */
internal fun thinkingText(raw: String): String {
    val start = raw.indexOf(THINK_OPEN)
    if (start < 0) return ""
    val bodyStart = start + THINK_OPEN.length
    val end = raw.indexOf(THINK_CLOSE, bodyStart)
    return if (end < 0) raw.substring(bodyStart) else raw.substring(bodyStart, end)
}

/** 去除思考段后的答案；思考未结束时暂时为空。 */
internal fun answerText(raw: String): String {
    val start = raw.indexOf(THINK_OPEN)
    if (start < 0) return raw.trimStart()
    val end = raw.indexOf(THINK_CLOSE, start)
    return if (end < 0) "" else raw.substring(end + THINK_CLOSE.length).trimStart()
}

/** 对话 prompt：只谈诗，不要编造；短答优先。 */
internal fun buildChatPrompt(question: String): String =
    "你是古典文学助教。仅依据可靠的文学常识回答，不编造作者生平、年代与典故出处；" +
        "不确定处标注「待考」。回答简洁，控制在 200 字以内。\n用户问：$question"

// ---------------------------------------------------------------------------
// 持久化
// ---------------------------------------------------------------------------

/**
 * 对话历史存 JSON 文件，不走 Room（避免为聊天记录提升数据库版本/触发迁移）。
 * 最多保留 30 个会话；每个会话最多 200 条消息。
 */
private class ChatHistoryStore(context: Context) {

    private val file = File(context.filesDir, "chat_history.json")

    suspend fun load(): List<ChatConversation> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.isFile) return@runCatching emptyList()
            val root = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until root.length()) {
                    val o = root.optJSONObject(i) ?: continue
                    val id = o.optLong("id")
                    if (id == 0L) continue
                    val turnsArray = o.optJSONArray("turns") ?: JSONArray()
                    val turns = buildList {
                        for (j in 0 until turnsArray.length()) {
                            val t = turnsArray.optJSONObject(j) ?: continue
                            val text = t.optString("text")
                            val fromUser = t.optBoolean("fromUser")
                            if (text.isBlank() && !fromUser) continue
                            add(
                                ChatMessage(
                                    text = text,
                                    fromUser = fromUser,
                                    thinking = t.optString("thinking"),
                                ),
                            )
                        }
                    }
                    add(
                        ChatConversation(
                            id = id,
                            title = o.optString("title", "历史对话"),
                            createdAt = o.optLong("createdAt"),
                            updatedAt = o.optLong("updatedAt"),
                            turns = turns,
                        ),
                    )
                }
            }.sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    suspend fun save(conversations: List<ChatConversation>) = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONArray()
            conversations
                .sortedByDescending { it.updatedAt }
                .take(30)
                .forEach { conversation ->
                    val turns = JSONArray()
                    conversation.turns.takeLast(200).forEach { message ->
                        turns.put(
                            JSONObject()
                                .put("text", message.text)
                                .put("fromUser", message.fromUser)
                                .put("thinking", message.thinking),
                        )
                    }
                    root.put(
                        JSONObject()
                            .put("id", conversation.id)
                            .put("title", conversation.title)
                            .put("createdAt", conversation.createdAt)
                            .put("updatedAt", conversation.updatedAt)
                            .put("turns", turns),
                    )
                }
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(root.toString(), Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        }
    }
}
