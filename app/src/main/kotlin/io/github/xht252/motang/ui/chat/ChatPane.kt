package io.github.xht252.motang.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.xht252.motang.ui.theme.LocalInkTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 对话页。
 *
 * 设计遵循 UI Skill：宣纸底、墨字、印章红点缀；用户消息右对齐，AI 消息左对齐；
 * 触控目标 ≥ 48dp；输入区处理 IME inset。
 */
@Composable
fun ChatPane(
    messages: List<ChatMessage>,
    input: String,
    busy: Boolean,
    keepThink: Boolean,
    conversationId: Long?,
    conversationTitle: String?,
    conversations: List<ChatConversation>,
    currentId: Long?,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onToggleThink: (Boolean) -> Unit,
    onNewConversation: () -> Unit,
    onSelectConversation: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalInkTokens.current
    val listState = rememberLazyListState()
    var showHistory by rememberSaveable { mutableStateOf(false) }

    // 切换会话或消息条数变化时贴底；流式增量不触发滚动，避免每 token 抖动。
    LaunchedEffect(conversationId, messages.size) {
        if (messages.isNotEmpty()) {
            listState.scrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("问诗", style = MaterialTheme.typography.headlineSmall, color = tokens.ink)
                Text(
                    text = conversationTitle ?: "新对话",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.pencil,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = { showHistory = true }) { Text("历史") }
            TextButton(onClick = onNewConversation) { Text("新对话") }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = keepThink,
                onClick = { onToggleThink(!keepThink) },
                label = { Text("显示思考") },
            )
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            if (messages.isNotEmpty()) {
                Text(
                    "${messages.size} 条",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.pencil,
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(messages) { message ->
                if (message.fromUser) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Box(
                            modifier = Modifier
                                .widthIn(max = tokens.maxReadingWidth * 0.8f)
                                .background(tokens.paperDeep, RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.ink,
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = tokens.maxReadingWidth),
                    ) {
                        if (message.thinking.isNotBlank()) {
                            ThinkingBlock(message.thinking)
                        }
                        Text(
                            text = message.text.ifBlank {
                                if (message.thinking.isNotBlank()) "" else "思考中…"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.ink,
                        )
                    }
                }
            }
        }

        OutlinedTextField(
            value = input,
            onValueChange = onInputChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("问点什么，例如：这首诗好在哪里？") },
            enabled = !busy,
            maxLines = 4,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (busy) {
                Text(
                    "生成中…",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.pencil,
                    modifier = Modifier.weight(1f),
                )
            }
            Button(onClick = onSend, enabled = !busy && input.isNotBlank()) {
                Text(if (busy) "生成中…" else "发送")
            }
        }
    }

    if (showHistory) {
        ConversationHistoryDialog(
            conversations = conversations,
            currentId = currentId,
            onSelect = onSelectConversation,
            onNew = onNewConversation,
            onDismiss = { showHistory = false },
        )
    }
}

/** 可折叠的思考过程；默认收起，避免长思考淹没答案。 */
@Composable
private fun ThinkingBlock(text: String) {
    val tokens = LocalInkTokens.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "收起思考过程" else "思考过程（${text.length} 字）")
        }
        if (expanded) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.pencil,
            )
        }
    }
}

@Composable
private fun ConversationHistoryDialog(
    conversations: List<ChatConversation>,
    currentId: Long?,
    onSelect: (Long) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = LocalInkTokens.current
    val ordered = conversations.sortedByDescending { it.updatedAt }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("历史对话") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    onNew()
                    onDismiss()
                }) { Text("+ 新对话") }

                if (ordered.isEmpty()) {
                    Text(
                        "还没有历史对话",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.pencil,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                    ) {
                        items(ordered, key = { it.id }) { conversation ->
                            TextButton(
                                onClick = {
                                    onSelect(conversation.id)
                                    onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            conversation.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = tokens.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (conversation.id == currentId) {
                                            Text(
                                                "当前",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = tokens.seal,
                                            )
                                        }
                                    }
                                    Text(
                                        "${conversation.turns.count { !it.fromUser }} 条回答 · " +
                                            formatTime(conversation.updatedAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.pencil,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

private fun formatTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
