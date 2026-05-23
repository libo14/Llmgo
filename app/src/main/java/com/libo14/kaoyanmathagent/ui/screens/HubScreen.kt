package com.libo14.kaoyanmathagent.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.libo14.kaoyanmathagent.data.LearningAssetEntity
import com.libo14.kaoyanmathagent.ui.AppUiState
import com.libo14.kaoyanmathagent.ui.AppViewModel
import com.libo14.kaoyanmathagent.ui.render.parseStructuredAnswer

private val HubBackground = Color(0xFFF6F8FC)
private val Navy = Color(0xFF182235)
private val Blue = Color(0xFF5A63FF)
private val UiInk = Color(0xFF0F172A)
private val UiMuted = Color(0xFF64748B)
private val UiLine = Color(0xFFE2E8F0)
private val UiCard = Color(0xFFFFFFFF)
private val UiSoft = Color(0xFFF1F5F9)
private val UiAccent = Color(0xFF4F46E5)
private val UiGood = Color(0xFF059669)
private val UiWarn = Color(0xFFD97706)
private val UiDanger = Color(0xFFDC2626)

@Composable
fun HubScreen(state: AppUiState, actions: AppViewModel) {
    LazyColumn(
        modifier = Modifier.background(HubBackground),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 18.dp)
    ) {
        item { HubHeader(state, actions) }
        item { TodayReviewCard(state, actions) }
        item { QueueHeader(state) }
        if (state.hubItems.isEmpty()) {
            item { EmptyQueueCard(state) }
        } else {
            items(items = state.hubItems, key = { it.id }) { item ->
                ReviewQueueCard(item = item, onClick = { actions.openAsset(item) })
            }
        }
    }
}

@Composable
private fun HubHeader(state: AppUiState, actions: AppViewModel) {
    Column(Modifier.fillMaxWidth()) {
        Text("知识收藏夹", color = UiInk, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SearchBox(state, actions, Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            FilterButton(
                active = state.hubFilter != "all",
                onClick = {
                    actions.setHubFilter(if (state.hubFilter == "due") "all" else "due")
                }
            )
        }
    }
}

@Composable
private fun SearchBox(state: AppUiState, actions: AppViewModel, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(48.dp)
            .background(Color(0xFFEFF3F9), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        BasicTextField(
            value = state.hubQuery,
            onValueChange = actions::updateHubQuery,
            modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(color = UiInk, fontSize = 16.sp),
            singleLine = true,
            decorationBox = { inner ->
                if (state.hubQuery.isBlank()) {
                    Text("⌕  搜索知识点...", color = Color(0xFF93A2B7), fontSize = 16.sp)
                }
                inner()
            }
        )
    }
}

@Composable
private fun FilterButton(active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .width(44.dp)
            .height(48.dp)
            .background(if (active) Color(0xFFE9EEFF) else Color(0xFFEFF3F9), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text("▽", color = if (active) Blue else Color(0xFF40516B), fontSize = 23.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TodayReviewCard(state: AppUiState, actions: AppViewModel) {
    val sessionCount = minOf(state.hubDueCount, state.settings.dailyReviewLimit)
    Column(
        Modifier
            .fillMaxWidth()
            .background(UiCard, RoundedCornerShape(10.dp))
            .border(1.dp, UiLine, RoundedCornerShape(10.dp))
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("♨ 今日复习", color = UiInk, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("艾宾浩斯智能调度", color = Color(0xFF8C9AB0), fontSize = 12.sp)
        }
        Spacer(Modifier.height(22.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ReviewMetric(state.hubDueCount, "待复习", UiDanger, Modifier.weight(1f))
            DividerLine()
            ReviewMetric(state.hubNewCount, "新卡片", Blue, Modifier.weight(1f))
            DividerLine()
            ReviewMetric(state.hubMasteredCount, "已掌握", UiGood, Modifier.weight(1f))
        }
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .background(Navy, RoundedCornerShape(6.dp))
                .clickable { actions.startReviewSession() },
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (state.hubDueCount > 0) "▶  开始复习 ($sessionCount)" else "今日已完成",
                color = UiCard,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ReviewMetric(value: Int, label: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), color = color, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color(0xFF30425F), fontSize = 13.sp)
    }
}

@Composable
private fun DividerLine() {
    Box(
        Modifier
            .width(1.dp)
            .height(28.dp)
            .background(UiLine)
    )
}

@Composable
private fun QueueHeader(state: AppUiState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (state.hubFilter == "all") "全部收藏" else "复习队列",
            color = UiInk,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        Text("按遗忘临界点排序", color = Color(0xFF8C9AB0), fontSize = 13.sp)
    }
}

@Composable
private fun EmptyQueueCard(state: AppUiState) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(UiCard, RoundedCornerShape(18.dp))
            .border(1.dp, UiLine, RoundedCornerShape(18.dp))
            .padding(18.dp)
    ) {
        Text(
            if (state.hubQuery.isNotBlank()) "没有搜到相关资料" else "今天没有到期卡片",
            color = UiInk,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (state.hubQuery.isNotBlank()) {
                "换一个知识点、题型或关键词再试试。"
            } else {
                "已掌握的卡片会按照艾宾浩斯间隔自动推迟，遗忘或模糊的卡片会更快回到这里。"
            },
            color = UiMuted,
            fontSize = 14.sp,
            lineHeight = 21.sp
        )
    }
}

@Composable
private fun ReviewQueueCard(item: LearningAssetEntity, onClick: () -> Unit) {
    val state = reviewState(item)
    val title = reviewCardTitle(item)
    Column(
        Modifier
            .fillMaxWidth()
            .background(UiCard, RoundedCornerShape(18.dp))
            .border(1.dp, UiLine.copy(alpha = 0.72f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Row(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(116.dp)
                    .background(state.color, RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp))
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                Text(title, color = UiInk, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                Spacer(Modifier.height(10.dp))
                Text(state.text, color = state.color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tagsFor(item).take(2).forEach { tag ->
                        SmallTag(tag)
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallTag(text: String) {
    Box(
        Modifier
            .background(UiSoft, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text("# $text", color = Color(0xFF52647E), fontSize = 12.sp)
    }
}

private data class CardReviewState(val text: String, val color: Color)

private fun reviewState(item: LearningAssetEntity): CardReviewState {
    val now = System.currentTimeMillis()
    return when {
        item.reviewDueAt <= now && item.reviewLapses > 0 -> CardReviewState("ⓘ 已到期 · 亟待复习", UiDanger)
        item.reviewDueAt <= now -> CardReviewState("ⓘ 已到期 · 今日复习", UiWarn)
        item.reviewRepetitions == 0 -> CardReviewState("▣ 新加入 · 尚未学习", Blue)
        item.mastery >= 90 -> CardReviewState("✓ ${daysUntilReview(item.reviewDueAt)}天后复习 · 已掌握", UiGood)
        else -> CardReviewState("◷ ${daysUntilReview(item.reviewDueAt)}天后复习 · 待巩固", UiAccent)
    }
}

private fun tagsFor(item: LearningAssetEntity): List<String> {
    val explicitKnowledge = item.knowledgePoints
        .split("，", ",", "、", "；", ";", "\n")
        .map { it.trim().removePrefix("#") }
        .filter { it.isNotBlank() && !isGenericTag(it) }
    val searchable = listOf(item.title, item.knowledgePoints, item.content).joinToString("\n")
    val inferred = mathKnowledgeTags
        .filter { tag -> tag.markers.any { searchable.contains(it, ignoreCase = true) } }
        .map { it.label }
    return (explicitKnowledge.filter { knowledgeTagLabels.contains(it) } + inferred)
        .distinct()
        .ifEmpty { listOf("待归类") }
}

private fun reviewCardTitle(item: LearningAssetEntity): String {
    val sections = parseStructuredAnswer(item.content)
    val candidates = listOf(
        sections.firstOrNull { it.title == "原题" }?.content,
        sections.firstOrNull { it.title == "题目识别" }?.content,
        sections.firstOrNull { it.title == "核心问题" }?.content,
        item.title,
        item.content
    )
    return candidates
        .map { cleanReviewTitle(it.orEmpty()) }
        .firstOrNull { it.isNotBlank() && !isGenericTitle(it) }
        ?: "待整理复习卡"
}

private fun cleanReviewTitle(value: String): String {
    val firstLine = value.lineSequence()
        .map { it.trim() }
        .firstOrNull { line ->
            line.isNotBlank() &&
                !line.startsWith("#") &&
                !line.startsWith("!") &&
                !line.startsWith("http", ignoreCase = true)
        }
        .orEmpty()
    return firstLine
        .replace(Regex("""^[-*•\d.、\s]+"""), "")
        .replace(Regex("""!\[[^\]]*]\([^)]+\)"""), "")
        .replace(Regex("""https?://\S+"""), "")
        .replace(Regex("""\\[A-Za-z]+"""), "公式")
        .replace(Regex("""[#*_`>{}\[\]]"""), "")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '：', ':', '，', ',', '。')
        .take(42)
}

private fun isGenericTitle(value: String): Boolean {
    val text = value.trim()
    val generic = setOf("对话总结", "复习卡", "复习卡片", "图片题目", "这道题", "数学题解析", "原题未识别成功", "题目未收到", "核心问题")
    return text.isBlank() || text in generic || (text.length <= 4 && text.contains("题"))
}

private fun isGenericTag(value: String): Boolean {
    val text = value.trim()
    return text in setOf("对话总结", "追问合集", "复习卡", "题目解析", "资料", "知识点") || text.length > 12
}

private data class MathKnowledgeTag(val label: String, val markers: List<String>)

private val mathKnowledgeTags = listOf(
    MathKnowledgeTag("级数", listOf("级数", "收敛", "发散", "幂级数", "p-级数")),
    MathKnowledgeTag("线面积分", listOf("线积分", "面积分", "曲线积分", "曲面积分")),
    MathKnowledgeTag("二重积分", listOf("二重积分", "积分区域")),
    MathKnowledgeTag("三重积分", listOf("三重积分")),
    MathKnowledgeTag("概率", listOf("概率", "随机变量", "分布函数", "期望", "方差")),
    MathKnowledgeTag("向量", listOf("向量", "线性相关", "线性无关", "向量组")),
    MathKnowledgeTag("矩阵", listOf("矩阵", "特征值", "特征向量", "相似对角化", "秩")),
    MathKnowledgeTag("极限", listOf("极限", "\\lim")),
    MathKnowledgeTag("导数", listOf("导数", "可导", "求导")),
    MathKnowledgeTag("微分方程", listOf("微分方程")),
    MathKnowledgeTag("中值定理", listOf("中值定理", "罗尔", "拉格朗日", "柯西")),
    MathKnowledgeTag("泰勒公式", listOf("泰勒", "Taylor"))
)

private val knowledgeTagLabels = mathKnowledgeTags.map { it.label }.toSet()

private fun daysUntilReview(dueAt: Long): Int {
    val diff = (dueAt - System.currentTimeMillis()).coerceAtLeast(0L)
    return ((diff + 86_399_999L) / 86_400_000L).toInt()
}
