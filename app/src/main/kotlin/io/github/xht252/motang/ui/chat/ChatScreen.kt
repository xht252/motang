package io.github.xht252.motang.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xht252.motang.llm.LlmClient
import kotlinx.coroutines.launch

/**
 * 对话页容器：持有消息与输入状态，负责调用端侧模型。
 *
 * 放在这里而不是 MotangApp，避免把 5~6 个参数继续向下透传。
 */
@Composable
fun ChatScreen(
    llmClient: LlmClient,
    modelPath: String,
    modifier: Modifier = Modifier,
) {
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var keepThink by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun send() {
        val question = input.trim()
        if (question.isEmpty() || busy) return
        if (modelPath.isBlank()) {
            messages = messages + ChatMessage(question, fromUser = true) +
                ChatMessage("尚未安装端侧模型，请到「设置 → 模型管理」下载。", fromUser = false)
            input = ""
            return
        }
        input = ""
        busy = true
        messages = messages + ChatMessage(question, fromUser = true) + ChatMessage("", fromUser = false)

        scope.launch {
            runCatching { llmClient.loadModel(modelPath, 4, 2048) }
            runCatching {
                llmClient.generateStream(
                    prompt = buildChatPrompt(question),
                    // 思考模式会先消耗一段 tokens；上限给足，避免思考未闭合就没有答案。
                    maxTokens = if (keepThink) 768 else 384,
                    temperature = 0.4f,
                    keepThink = keepThink,
                ) { delta ->
                    // 累积原始输出，再拆成「思考过程」与「答案」。
                    val last = messages.last()
                    val raw = last.raw + delta
                    messages = messages.dropLast(1) +
                        last.copy(
                            raw = raw,
                            text = answerText(raw),
                            thinking = thinkingText(raw),
                        )
                }
            }.onFailure {
                messages = messages.dropLast(1) +
                    messages.last().copy(text = "生成失败：${it.message}")
            }
            // 思考模式可能把 token 全用在思考段（尤其热约束减半时），给明确提示。
            val last = messages.last()
            if (last.text.isBlank() && last.thinking.isNotBlank()) {
                messages = messages.dropLast(1) + last.copy(
                    text = "（思考未结束，未生成最终答案。可关闭「显示思考」后重试。）",
                )
            }
            busy = false
        }
    }

    ChatPane(
        messages = messages,
        input = input,
        busy = busy,
        keepThink = keepThink,
        onToggleThink = { keepThink = it },
        onInputChange = { input = it },
        onSend = { send() },
        modifier = modifier,
    )
}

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
private fun buildChatPrompt(question: String): String =
    "你是古典文学助教。仅依据可靠的文学常识回答，不编造作者生平、年代与典故出处；" +
        "不确定处标注「待考」。回答简洁，控制在 200 字以内。\n用户问：$question"
