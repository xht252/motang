package io.github.xht252.motang.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.xht252.motang.MotangApplication
import io.github.xht252.motang.llm.LlmClient

/**
 * 对话页容器。
 *
 * 消息、输入、思考开关与历史会话都在 [ChatViewModel] 中，切换页面/旋转不丢；
 * 历史会话落盘到 `files/chat_history.json`，支持多会话选择。
 */
@Composable
fun ChatScreen(
    llmClient: LlmClient,
    modelPath: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? MotangApplication ?: return
    val viewModel: ChatViewModel = viewModel(factory = ChatViewModel.factory(app))
    val ui by viewModel.ui.collectAsState()

    ChatPane(
        messages = ui.turns,
        input = ui.input,
        busy = ui.busy,
        keepThink = ui.keepThink,
        conversationId = ui.currentId,
        conversationTitle = ui.current?.title,
        conversations = ui.conversations,
        currentId = ui.currentId,
        onInputChange = viewModel::onInputChange,
        onSend = { viewModel.send(llmClient, modelPath, ui.input) },
        onToggleThink = viewModel::setKeepThink,
        onNewConversation = viewModel::newConversation,
        onSelectConversation = viewModel::selectConversation,
        modifier = modifier,
    )
}
