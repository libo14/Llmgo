package com.libo14.kaoyanmathagent.ui.screens

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.libo14.kaoyanmathagent.R
import com.libo14.kaoyanmathagent.data.LearningAssetEntity
import com.libo14.kaoyanmathagent.data.ThreadMessageEntity
import com.libo14.kaoyanmathagent.ui.AppUiState
import com.libo14.kaoyanmathagent.ui.AppViewModel
import com.libo14.kaoyanmathagent.ui.render.AutoHeightArticleWebView
import com.libo14.kaoyanmathagent.ui.render.parseStructuredAnswer
import kotlinx.coroutines.flow.distinctUntilChanged

private val ChatBackground = Color(0xFFF6F8FC)
private val UserBubble = Color(0xFFFFFFFF)
private val InputBackground = Color(0xFFFFFFFF)
private val IconSoft = Color(0xFFEFF3FA)
private val Card = Color(0xFFFFFFFF)
private val Ink = Color(0xFF0F172A)
private val Line = Color(0xFFE2E8F0)
private val Muted = Color(0xFF64748B)
private val Soft = Color(0xFFF1F5F9)
private val Accent = Color(0xFF4F46E5)

@Composable
fun StudyScreen(
    state: AppUiState,
    actions: AppViewModel,
    openCamera: () -> Unit,
    openGallery: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(ChatBackground)
    ) {
        ChatTopBar(state, actions)
        ConversationBody(
            contextAsset = state.activeContextAsset,
            messages = state.chatMessages,
            loading = state.loading,
            status = state.status,
            error = state.errorMessage,
            onRetry = actions::retryLastConversationMessage,
            onDismissError = actions::clearError,
            modifier = Modifier.weight(1f)
        )
        ConversationComposer(state, actions, openCamera, openGallery)
    }
}

@Composable
private fun ChatTopBar(state: AppUiState, actions: AppViewModel) {
    val canFavorite = !state.loading && (state.currentThreadId != null || state.currentResult != null)
    val favorited = state.currentConversationSummary != null
    Row(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = actions::startNewQuestion,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Text("新对话", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        TextButton(
            onClick = { actions.saveCurrentConversationSummary("foundation") },
            enabled = canFavorite,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Text(
                if (favorited) "已收藏" else "收藏",
                color = if (canFavorite) Accent else Muted.copy(alpha = 0.52f),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun ConversationBody(
    contextAsset: LearningAssetEntity?,
    messages: List<ThreadMessageEntity>,
    loading: Boolean,
    status: String,
    error: String?,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    var stickToBottom by remember { mutableStateOf(true) }
    val latestMessageId = messages.lastOrNull()?.id

    LaunchedEffect(listState) {
        snapshotFlow { listState.isNearBottom() }
            .distinctUntilChanged()
            .collect { stickToBottom = it }
    }

    LaunchedEffect(latestMessageId) {
        if (messages.isNotEmpty() && stickToBottom) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }
    Column(modifier.fillMaxWidth()) {
        if (contextAsset != null) {
            AssetContextPreview(contextAsset)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 14.dp)
        ) {
            if (messages.isEmpty()) {
                item { Spacer(Modifier.height(80.dp)) }
            } else {
                items(messages, key = { it.id }) { message ->
                    MessageBubble(message)
                }
            }
            if (loading) {
                item { ThinkingCard(status.ifBlank { "正在思考" }) }
            }
            if (error != null && !loading) {
                item {
                    ConversationErrorCard(
                        message = error,
                        onRetry = onRetry,
                        onDismiss = onDismissError
                    )
                }
            }
        }
    }
}

@Composable
private fun AssetContextPreview(asset: LearningAssetEntity) {
    var expanded by remember(asset.id) { mutableStateOf(false) }
    val sections = remember(asset.content) { parseStructuredAnswer(asset.content) }
    val question = listOf(
        sections.firstOrNull { it.title == "问题" }?.content,
        sections.firstOrNull { it.title == "题目识别" }?.content,
        sections.firstOrNull { it.title == "核心问题" }?.content,
        asset.title
    ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
    val core = sections.firstOrNull { it.title == "核心问题" }?.content.orEmpty()
    val tags = asset.knowledgePoints
        .split("，", ",", "、", "；", ";", "\n")
        .map { it.trim().removePrefix("#") }
        .filter { it.isNotBlank() }
        .take(3)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .background(Card, RoundedCornerShape(18.dp))
            .border(1.dp, Line.copy(alpha = 0.72f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("复习卡片", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                Text(if (expanded) "收起" else "展开", color = Accent, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            cleanAssetPreviewLine(question).ifBlank { "围绕当前收藏资料继续追问" },
            color = Ink,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            maxLines = if (expanded) 5 else 2,
            overflow = TextOverflow.Ellipsis
        )
        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.forEach { tag ->
                    Box(
                        Modifier
                            .background(Soft, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("# $tag", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        }
        if (expanded && core.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                cleanAssetPreviewLine(core),
                color = Muted,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun cleanAssetPreviewLine(value: String): String =
    value.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotBlank() && !it.startsWith("#") }
        .orEmpty()
        .replace(Regex("""[#*_`>{}\[\]]"""), "")
        .replace(Regex("""\s+"""), " ")
        .trim()

@Composable
private fun MessageBubble(message: ThreadMessageEntity) {
    val isUser = message.role == "user"
    if (isUser) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val bubbleMaxWidth = maxWidth * 0.78f
            if (message.imageUri == null) {
                Text(
                    text = message.content,
                    color = Ink,
                    fontSize = 16.sp,
                    lineHeight = 23.sp,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .widthIn(max = bubbleMaxWidth)
                        .background(UserBubble, RoundedCornerShape(18.dp))
                        .border(1.dp, Line.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                )
            } else {
                Column(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .width(bubbleMaxWidth)
                        .background(UserBubble, RoundedCornerShape(18.dp))
                        .border(1.dp, Line.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    UserMessageImage(message.imageUri)
                    if (message.content.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(message.content, color = Ink, fontSize = 16.sp, lineHeight = 23.sp)
                    }
                }
            }
        }
    } else {
        AssistantMessage(message.content)
    }
}

@Composable
private fun AssistantMessage(content: String) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AssistantAvatar()
            Spacer(Modifier.width(8.dp))
            Text("llmgo", color = Color(0xFF50658A), fontSize = 14.sp)
        }
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier
                .fillMaxWidth(0.86f)
                .background(Card, RoundedCornerShape(18.dp))
                .border(1.dp, Line.copy(alpha = 0.72f), RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            val canShowPlain = content.length < 420 &&
                !content.contains("\\") &&
                !content.contains("#") &&
                !content.contains("**") &&
                !content.contains("$")
            if (canShowPlain) {
                Text(content, color = Ink, fontSize = 16.sp, lineHeight = 25.sp)
            } else {
                ScrollableAnswer(markdown = content)
            }
        }
    }
}

@Composable
private fun ThinkingCard(text: String) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AssistantAvatar()
            Spacer(Modifier.width(8.dp))
            Text("llmgo", color = Color(0xFF50658A), fontSize = 14.sp)
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .background(Card, RoundedCornerShape(18.dp))
                .border(1.dp, Line.copy(alpha = 0.72f), RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(text, color = Muted, fontSize = 15.sp)
        }
    }
}

@Composable
private fun ConversationErrorCard(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth(0.86f)
            .background(Card, RoundedCornerShape(18.dp))
            .border(1.dp, Line.copy(alpha = 0.72f), RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text("这次没有识别成功", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(message, color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onRetry) { Text("重试", color = Accent, fontSize = 13.sp) }
            TextButton(onClick = onDismiss) { Text("知道了", color = Muted, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun AssistantAvatar() {
    Box(
        Modifier
            .size(32.dp)
            .background(Card, CircleShape)
            .border(1.dp, Line.copy(alpha = 0.72f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.llmgo_icon),
            contentDescription = "llmgo",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
        )
    }
}

@Composable
private fun ScrollableAnswer(markdown: String) {
    AutoHeightArticleWebView(
        markdown = markdown,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 220.dp, max = 960.dp),
        allowInternalScroll = true,
        compact = false,
        hiddenUntilRendered = false,
        autoHeight = true,
        autoHeightInitialHeight = 360.dp,
        autoHeightMaxHeight = 960.dp,
        autoHeightUpdateThreshold = 4.dp,
        forceInternalScroll = true
    )
}

private fun LazyListState.isNearBottom(bufferItems: Int = 1): Boolean {
    val info = layoutInfo
    val total = info.totalItemsCount
    if (total == 0) return true
    val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return true
    return lastVisible >= total - 1 - bufferItems
}

@Composable
private fun UserMessageImage(imageUri: String) {
    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(Soft, RoundedCornerShape(13.dp))
            .border(1.dp, Line.copy(alpha = 0.65f), RoundedCornerShape(13.dp)),
        factory = { context ->
            android.widget.ImageView(context).apply {
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        },
        update = { view -> view.setImageURI(Uri.parse(imageUri)) }
    )
}

@Composable
private fun ConversationComposer(
    state: AppUiState,
    actions: AppViewModel,
    openCamera: () -> Unit,
    openGallery: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        if (state.imageUri != null) {
            ComposerImageThumbnail(uri = state.imageUri, onRemove = { actions.setImage(null) })
            Spacer(Modifier.height(6.dp))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(InputBackground, RoundedCornerShape(30.dp))
                .border(1.dp, Line.copy(alpha = 0.7f), RoundedCornerShape(30.dp))
                .padding(start = 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AttachCircle(openCamera, openGallery)
            Spacer(Modifier.width(10.dp))
            ComposerField(
                value = state.input,
                onValue = { actions.updateInput(it.take(1200)) },
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            SendCircle(
                enabled = !state.loading && (state.input.isNotBlank() || state.imageUri != null),
                onClick = actions::sendConversationMessage
            )
        }
    }
}

@Composable
private fun ComposerImageThumbnail(uri: Uri, onRemove: () -> Unit) {
    Box(
        Modifier
            .width(92.dp)
            .height(70.dp)
    ) {
        AndroidView(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(82.dp)
                .height(62.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Soft, RoundedCornerShape(14.dp))
                .border(1.dp, Line, RoundedCornerShape(14.dp)),
            factory = { context ->
                android.widget.ImageView(context).apply {
                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                }
            },
            update = { imageView -> imageView.setImageURI(uri) }
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(22.dp)
                .background(Ink, CircleShape)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Text("x", color = Card, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ComposerField(value: String, onValue: (String) -> Unit, modifier: Modifier = Modifier) {
    BasicTextField(
        value = value,
        onValueChange = onValue,
        modifier = modifier,
        textStyle = TextStyle(fontSize = 16.sp, color = Ink, lineHeight = 22.sp),
        maxLines = 2,
        decorationBox = { innerTextField ->
            if (value.isBlank()) {
                Text(
                    "输入你的解答或追问...",
                    color = Color(0xFF9AA8BC),
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            innerTextField()
        }
    )
}

@Composable
private fun AttachCircle(onCamera: () -> Unit, onGallery: () -> Unit) {
    var showPicker by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(42.dp)
            .background(IconSoft, CircleShape)
            .clickable { showPicker = true },
        contentAlignment = Alignment.Center
    ) {
        Text("+", color = Color(0xFF8EA0B8), fontSize = 28.sp, fontWeight = FontWeight.Light)
    }
    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            containerColor = Card,
            title = { Text("选择题目图片", color = Ink, fontWeight = FontWeight.Bold) },
            text = { Text("拍照识题，或从相册选择已有图片。", color = Muted) },
            confirmButton = {
                TextButton(onClick = {
                    showPicker = false
                    onCamera()
                }) { Text("拍照", color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPicker = false
                    onGallery()
                }) { Text("相册", color = Accent) }
            }
        )
    }
}

@Composable
private fun SendCircle(enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(46.dp)
            .background(if (enabled) Accent else Color(0xFFD8DFEA), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text("➤", color = Card, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}
