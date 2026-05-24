package com.libo14.kaoyanmathagent.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.libo14.kaoyanmathagent.data.LearningAssetEntity
import com.libo14.kaoyanmathagent.orchestrator.FollowUpResult
import com.libo14.kaoyanmathagent.orchestrator.SolveResult
import com.libo14.kaoyanmathagent.ui.AppUiState
import com.libo14.kaoyanmathagent.ui.AppViewModel
import com.libo14.kaoyanmathagent.ui.ReaderSource
import com.libo14.kaoyanmathagent.ui.render.AnswerSection
import com.libo14.kaoyanmathagent.ui.render.ArticleWebView
import com.libo14.kaoyanmathagent.ui.render.ArticleWebViewController
import com.libo14.kaoyanmathagent.ui.render.parseStructuredAnswer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val UiPaper = Color(0xFFF8FAFC)
private val UiInk = Color(0xFF0F172A)
private val UiMuted = Color(0xFF64748B)
private val UiLine = Color(0xFFE2E8F0)
private val UiCard = Color(0xFFFFFFFF)
private val UiAccent = Color(0xFF4F46E5)
private val UiAccentSoft = Color(0xFFE0E7FF)
private val UiGood = Color(0xFF059669)
private val UiWarn = Color(0xFFD97706)
private val UiDanger = Color(0xFFDC2626)

@Composable
private fun UiChip(
    text: String,
    active: Boolean = false,
    tone: Color = UiAccent
) {
    Box(
        Modifier
            .background(if (active) tone else Color(0xFFF1F5F9), RoundedCornerShape(50))
            .border(1.dp, if (active) tone else UiLine, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text,
            color = if (active) UiCard else UiMuted,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun UiReadingAction(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)) {
        Text(text, color = UiInk, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ReaderScreen(
    state: AppUiState,
    actions: AppViewModel,
    openGallery: () -> Unit
) {
    if (state.readerSource == ReaderSource.FollowUp) {
        FollowUpReaderScreen(state, actions)
        return
    }
    val content = readerContent(state) ?: return
    val webViewController = remember { ArticleWebViewController() }
    val sections = remember(content.markdown) { parseStructuredAnswer(content.markdown) }
    var quickRailExpanded by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .background(UiPaper)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        ReaderTopBar(state, content.title, actions)
        if (state.readerSource == ReaderSource.Asset) {
            Spacer(Modifier.height(8.dp))
            ReaderAssetStatusStrip(content.meta)
            Spacer(Modifier.height(8.dp))
        } else {
            Spacer(Modifier.height(10.dp))
            ReaderActions(state, actions, openGallery)
            Spacer(Modifier.height(10.dp))
            if (content.meta.isNotBlank()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(UiCard, RoundedCornerShape(20.dp))
                        .border(1.dp, UiLine, RoundedCornerShape(20.dp))
                        .padding(14.dp)
                ) {
                    Text(content.title, color = UiInk, fontSize = 18.sp, fontWeight = FontWeight.Medium, lineHeight = 25.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(content.meta, color = UiMuted, fontSize = 12.sp, lineHeight = 18.sp)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(UiCard, RoundedCornerShape(22.dp))
                .border(1.dp, UiLine, RoundedCornerShape(22.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            ArticleWebView(
                markdown = content.markdown,
                structured = sections.isNotEmpty(),
                controller = webViewController
            )
            ReaderQuickRail(
                expanded = quickRailExpanded,
                sections = sections,
                state = state,
                actions = actions,
                onToggle = { quickRailExpanded = !quickRailExpanded },
                onDismiss = { quickRailExpanded = false },
                onJump = { section ->
                    webViewController.jumpTo(section.anchor)
                    quickRailExpanded = false
                }
            )
        }
        if (state.readerSource == ReaderSource.Asset) {
            state.selectedAsset?.let { asset ->
                Spacer(Modifier.height(10.dp))
                ReaderReviewBar(asset, actions)
            }
        }
    }
}

@Composable
private fun ReaderTopBar(state: AppUiState, title: String, actions: AppViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(UiCard, RoundedCornerShape(22.dp))
            .border(1.dp, UiLine, RoundedCornerShape(22.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = actions::closeReader, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
            Text("返回", color = UiAccent, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(10.dp))
        if (state.readerSource == ReaderSource.Asset) {
            Spacer(Modifier.weight(1f))
        } else {
            Column(Modifier.weight(1f)) {
                Text(
                    when (state.readerSource) {
                        ReaderSource.FollowUp -> "追问结果"
                        else -> "解析结果"
                    },
                    fontSize = 22.sp,
                    color = UiInk,
                    fontWeight = FontWeight.Bold
                )
                Text(title.take(32), color = UiMuted, fontSize = 12.sp, maxLines = 1)
            }
        }
        UiChip(
            readerStatusChipText(state),
            active = state.status.isNotBlank() || state.reviewSessionTotal > 0,
            tone = UiAccent
        )
    }
}

private fun readerStatusChipText(state: AppUiState): String =
    if (state.readerSource == ReaderSource.Asset && state.reviewSessionTotal > 0) {
        val progress = (state.reviewSessionCompleted + 1).coerceAtMost(state.reviewSessionTotal)
        "复习 $progress/${state.reviewSessionTotal}"
    } else {
        state.status.ifBlank { if (state.readerSource == ReaderSource.Asset) "收藏资料" else "阅读模式" }
    }

@Composable
private fun ReaderAssetStatusStrip(meta: String) {
    if (meta.isBlank()) return
    val parts = meta.split(" · ")
        .map { it.trim() }
        .filter { it.isNotBlank() && !looksLikeQuestionLabel(it) && !looksLikeYearSubjectLabel(it) }
    if (parts.isEmpty()) return
    val firstLine = parts.take(5).joinToString(" · ")
    val secondLine = parts.drop(5).joinToString(" · ")
    Column(
        Modifier
            .fillMaxWidth()
            .background(UiAccentSoft.copy(alpha = 0.62f), RoundedCornerShape(16.dp))
            .border(1.dp, UiAccent.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
            .padding(horizontal = 13.dp, vertical = 10.dp)
    ) {
        Text(firstLine, color = UiInk, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
        if (secondLine.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(secondLine, color = UiMuted, fontSize = 12.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun FollowUpReaderScreen(state: AppUiState, actions: AppViewModel) {
    val followUp = state.currentFollowUp ?: return
    var contextExpanded by remember { mutableStateOf(false) }
    val answerStructured = remember(followUp.followUpAnswer) {
        parseStructuredAnswer(followUp.followUpAnswer).isNotEmpty()
    }
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .background(UiPaper)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        ReaderTopBar(state, safeReaderTitle(followUp.originalQuestion), actions)
        Spacer(Modifier.height(10.dp))
        LazyRow {
            item { UiReadingAction("继续追问") { actions.continueFollowUp() } }
            item { UiReadingAction(threadBundleActionLabel(state)) { actions.saveCurrentThreadBundle("foundation") } }
            item { UiReadingAction("返回原解析") { actions.closeReader() } }
        }
        Spacer(Modifier.height(8.dp))
        FollowUpContextToggle(
            expanded = contextExpanded,
            onToggle = { contextExpanded = !contextExpanded }
        )
        if (contextExpanded) {
            Spacer(Modifier.height(8.dp))
            FollowUpOriginalContext(
                question = followUp.originalQuestion,
                answer = followUp.originalAnswer
            )
        }
        Spacer(Modifier.height(10.dp))
        FollowUpQuestionBlock(followUp.userQuestion)
        Spacer(Modifier.height(10.dp))
        FollowUpAnswerBlock(
            answer = followUp.followUpAnswer,
            structured = answerStructured,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun FollowUpContextToggle(
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .background(UiCard, RoundedCornerShape(16.dp))
            .border(1.dp, UiLine, RoundedCornerShape(16.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (expanded) "▼" else "▶", color = UiMuted, fontSize = 12.sp)
        Spacer(Modifier.width(8.dp))
        Text("原题与原答案", color = UiInk, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(if (expanded) "收起" else "展开", color = UiMuted, fontSize = 13.sp)
    }
}

@Composable
private fun FollowUpOriginalContext(
    question: String,
    answer: String
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(UiCard, RoundedCornerShape(18.dp))
            .border(1.dp, UiLine, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text("原题", color = UiInk, fontFamily = FontFamily.Serif, fontSize = 18.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            question.ifBlank { "暂无原题记录" },
            color = UiInk,
            fontSize = 15.sp,
            lineHeight = 23.sp
        )
        Spacer(Modifier.height(12.dp))
        Text("原答案", color = UiInk, fontFamily = FontFamily.Serif, fontSize = 18.sp)
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(230.dp)) {
            ArticleWebView(
                markdown = answer.ifBlank { "暂无原答案记录" },
                modifier = Modifier.fillMaxSize(),
                structured = parseStructuredAnswer(answer).isNotEmpty(),
                hiddenUntilRendered = true
            )
        }
    }
}

@Composable
private fun FollowUpQuestionBlock(question: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(UiAccentSoft.copy(alpha = 0.54f), RoundedCornerShape(16.dp))
            .border(1.dp, UiAccent.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp)
    ) {
        Text("我的问题", color = UiMuted, fontSize = 12.sp)
        Spacer(Modifier.height(5.dp))
        Text(
            question.ifBlank { "本次追问内容未记录" },
            color = UiInk,
            fontSize = 16.sp,
            lineHeight = 24.sp
        )
    }
}

@Composable
private fun FollowUpAnswerBlock(
    answer: String,
    structured: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(UiCard, RoundedCornerShape(22.dp))
            .border(1.dp, UiLine, RoundedCornerShape(22.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text("追问回答", color = UiInk, fontFamily = FontFamily.Serif, fontSize = 20.sp)
        Spacer(Modifier.height(8.dp))
        ArticleWebView(
            markdown = answer,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            structured = structured,
            hiddenUntilRendered = true
        )
    }
}

@Composable
private fun ReaderActions(state: AppUiState, actions: AppViewModel, openGallery: () -> Unit) {
    LazyRow {
        if (state.readerSource == ReaderSource.Asset) {
            item { UiReadingAction("继续追问") { actions.continueWithSelectedAsset() } }
            item { UiReadingAction(if (state.selectedAsset?.favorite == true) "取消收藏" else "收藏") { actions.toggleSelectedAssetFavorite() } }
            state.selectedAsset?.let { asset ->
                item { UiReadingAction("忘了") { actions.reviewAsset(asset.id, 1) } }
                item { UiReadingAction("模糊") { actions.reviewAsset(asset.id, 3) } }
                item { UiReadingAction("掌握") { actions.reviewAsset(asset.id, 5) } }
            }
        } else {
            item { UiReadingAction("追问") { actions.continueFollowUp() } }
            item { UiReadingAction(threadBundleActionLabel(state)) { actions.saveCurrentThreadBundle("foundation") } }
            item { UiReadingAction("改题") { actions.editCurrentQuestion() } }
            item {
                UiReadingAction("重传") {
                    actions.startNewQuestion()
                    openGallery()
                }
            }
            item { UiReadingAction("复习卡") { actions.saveCurrent("foundation", "review_card") } }
            item { UiReadingAction("收藏") { actions.saveCurrent("foundation", "favorite") } }
        }
    }
}

@Composable
private fun ReaderReviewBar(asset: LearningAssetEntity, actions: AppViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(UiCard, RoundedCornerShape(20.dp))
            .border(1.dp, UiLine, RoundedCornerShape(20.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("复习反馈", color = UiMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        ReviewAction("忘了", UiDanger, Modifier.weight(1f)) { actions.reviewAsset(asset.id, 1) }
        ReviewAction("模糊", UiWarn, Modifier.weight(1f)) { actions.reviewAsset(asset.id, 3) }
        ReviewAction("掌握", UiGood, Modifier.weight(1f)) { actions.reviewAsset(asset.id, 5) }
    }
}

@Composable
private fun ReviewAction(text: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(36.dp)
            .background(color.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
            .border(1.dp, color.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ReaderQuickRail(
    expanded: Boolean,
    sections: List<AnswerSection>,
    state: AppUiState,
    actions: AppViewModel,
    onToggle: () -> Unit,
    onDismiss: () -> Unit,
    onJump: (AnswerSection) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val handleHeightPx = with(density) { 96.dp.toPx() }
        val maxOffsetPx = with(density) { maxHeight.toPx() - handleHeightPx - 24.dp.toPx() }.coerceAtLeast(0f)
        var handleOffsetY by remember { mutableStateOf(0f) }
        val resolvedOffsetY = handleOffsetY.coerceIn(-maxOffsetPx / 2f, maxOffsetPx / 2f)

        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            if (expanded) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(onClick = onDismiss)
                )
                ReaderQuickPanel(
                    sections = sections,
                    state = state,
                    actions = actions,
                    onJump = onJump,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset { IntOffset(28.dp.roundToPx(), resolvedOffsetY.roundToInt()) }
                )
            }
            ReaderFloatingHandle(
                onToggle = onToggle,
                onDrag = { delta ->
                    handleOffsetY = (handleOffsetY + delta).coerceIn(-maxOffsetPx / 2f, maxOffsetPx / 2f)
                },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset((-7).dp.roundToPx(), resolvedOffsetY.roundToInt()) }
            )
        }
    }
}

@Composable
private fun ReaderQuickPanel(
    sections: List<AnswerSection>,
    state: AppUiState,
    actions: AppViewModel,
    onJump: (AnswerSection) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .width(184.dp)
            .shadow(10.dp, RoundedCornerShape(18.dp))
            .background(UiCard.copy(alpha = 0.97f), RoundedCornerShape(18.dp))
            .border(1.dp, UiLine, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 14.dp)
    ) {
        Text("目录", color = UiInk, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        if (sections.isEmpty()) {
            Text("当前资料暂无标准分区", color = UiMuted, fontSize = 12.sp, lineHeight = 18.sp)
        } else {
            sections.forEach { section ->
                QuickRailItem(section.title) { onJump(section) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("操作", color = UiMuted, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        if (state.readerSource == ReaderSource.Asset) {
            QuickRailItem("继续追问") { actions.continueWithSelectedAsset() }
            QuickRailItem(if (state.selectedAsset?.favorite == true) "取消收藏" else "收藏") {
                actions.toggleSelectedAssetFavorite()
            }
        } else {
            QuickRailItem("追问") { actions.continueFollowUp() }
            QuickRailItem(threadBundleActionLabel(state)) { actions.saveCurrentThreadBundle("foundation") }
            QuickRailItem("复习卡") { actions.saveCurrent("foundation", "review_card") }
            QuickRailItem("收藏") { actions.saveCurrent("foundation", "favorite") }
        }
    }
}

@Composable
private fun ReaderFloatingHandle(
    onToggle: () -> Unit,
    onDrag: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .width(38.dp)
            .height(38.dp)
            .shadow(7.dp, CircleShape)
            .background(UiAccentSoft.copy(alpha = 0.92f), CircleShape)
            .border(1.dp, UiAccent.copy(alpha = 0.24f), CircleShape)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.y)
                    }
                )
            }
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center
    ) {
        Text("⋯", color = UiAccent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun QuickRailItem(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(text, color = UiInk, fontSize = 14.sp, maxLines = 1)
    }
}

private data class ReaderContent(
    val title: String,
    val meta: String,
    val markdown: String
)

private fun readerContent(state: AppUiState): ReaderContent? =
    when (state.readerSource) {
        ReaderSource.Asset -> state.selectedAsset?.toReaderContent()
        ReaderSource.FollowUp -> null
        else -> state.currentResult?.toReaderContent()
    }

private fun LearningAssetEntity.toReaderContent(): ReaderContent {
    val displayTitle = safeReaderTitle(title)
    return ReaderContent(
        title = displayTitle,
        meta = "${assetTypeLabel(type)} · ${reviewStatusText(this)} · ${formatDate(updatedAt)}${if (favorite) " · 已收藏" else ""}",
        markdown = readerAssetMarkdown(content, displayTitle)
    )
}

private fun readerAssetMarkdown(markdown: String, title: String): String {
    val sections = parseStructuredAnswer(markdown)
    val hasQuestion = sections.any { it.title == "问题" || it.title == "题目识别" }
    if (hasQuestion || markdown.isBlank()) return markdown
    val coreQuestion = sections.firstOrNull { it.title == "核心问题" }?.content.orEmpty()
    val fallback = listOf(title, coreQuestion)
        .map { cleanReaderQuestionCandidate(it) }
        .firstOrNull { it.isNotBlank() && !looksLikeGenericReaderTitle(it) }
        .orEmpty()
    if (fallback.isBlank()) return markdown
    return "## 问题\n\n$fallback\n\n$markdown"
}

private fun cleanReaderQuestionCandidate(value: String): String =
    value.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotBlank() && !it.startsWith("#") }
        .orEmpty()
        .replace(Regex("""[#*_`>{}\[\]]"""), "")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '：', ':', '，', ',', '。')
        .take(80)

private fun looksLikeGenericReaderTitle(value: String): Boolean {
    val text = value.trim()
    val generic = setOf("对话总结", "复习卡", "复习卡片", "图片题目", "数学题解析", "原题未识别成功", "核心问题")
    return text.isBlank() || text in generic || (text.length <= 4 && text.contains("题"))
}

private fun SolveResult.toReaderContent(): ReaderContent =
    ReaderContent(
        title = safeReaderTitle(questionText),
        meta = if (route == "local_plus_model") {
            listOf("本地题库 + 模型解析", localMatchSummary).filter { it.isNotBlank() }.joinToString(" · ")
        } else {
            "模型解析"
        },
        markdown = answerMarkdown
    )

private fun safeReaderTitle(value: String): String {
    val firstLine = value.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotBlank() }
        .orEmpty()
        .removePrefix("#")
        .trim()
    val cleaned = firstLine
        .replace(Regex("""第\s*[\d一二三四五六七八九十]{1,3}\s*题"""), "")
        .replace(Regex("""\\\((.*?)\\\)"""), "公式")
        .replace(Regex("""\\\[(.*?)\\]"""), "公式")
        .replace(Regex("""\$\$(.*?)\$\$"""), "公式")
        .replace(Regex("""\$(.*?)\$"""), "公式")
        .replace(Regex("""[#*_`>{}\[\]]"""), "")
        .replace(Regex("""\\[A-Za-z]+"""), "公式")
        .replace(Regex("""\s+"""), " ")
        .trim()
    return cleaned.take(36).ifBlank { "数学题解析" }
}

private fun looksLikeQuestionLabel(value: String): Boolean =
    Regex("""^第\s*[\d一二三四五六七八九十]{1,3}\s*题$""").matches(value.trim())

private fun looksLikeYearSubjectLabel(value: String): Boolean =
    Regex("""^(19|20)\d{2}年\s*(数学[一二三]|数[一二三])?$""").matches(value.trim())

private fun assetTypeLabel(type: String): String = when (type) {
    "knowledge" -> "知识点"
    "question" -> "题目"
    "review_card" -> "复习卡"
    "thread_bundle" -> "追问合集"
    "conversation_summary" -> "对话总结"
    "similar_question" -> "同类题"
    else -> "资料"
}

private fun threadBundleActionLabel(state: AppUiState): String =
    if (state.currentThreadBundle != null) "已收藏整段" else "一键收藏整段"

private fun formatDate(value: Long): String =
    SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(value))

private fun reviewStatusText(item: LearningAssetEntity): String {
    val due = if (item.reviewDueAt <= System.currentTimeMillis()) "今日复习" else "下次 ${formatDate(item.reviewDueAt)}"
    val mastery = when {
        item.mastery >= 90 -> "已掌握"
        item.mastery >= 50 -> "待巩固"
        else -> "薄弱"
    }
    return "$due · $mastery · ${item.reviewIntervalDays}天间隔"
}
