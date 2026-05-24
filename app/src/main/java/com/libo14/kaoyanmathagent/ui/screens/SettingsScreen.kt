package com.libo14.kaoyanmathagent.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.libo14.kaoyanmathagent.data.ApiProfile
import com.libo14.kaoyanmathagent.ui.AppUiState
import com.libo14.kaoyanmathagent.ui.AppViewModel

private val Ink = Color(0xFF0F172A)
private val Muted = Color(0xFF64748B)
private val Line = Color(0xFFE2E8F0)
private val Card = Color(0xFFFFFFFF)
private val Soft = Color(0xFFF1F5F9)
private val Accent = Color(0xFF4F46E5)
private val AccentSoft = Color(0xFFE0E7FF)
private val Danger = Color(0xFFDC2626)

@Composable
private fun ThinField(label: String, value: String, onValue: (String) -> Unit, placeholder: String) {
    Text(label, fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 13.sp)
    Spacer(Modifier.height(7.dp))
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        placeholder = { Text(placeholder, color = Muted) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(14.dp)
    )
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun OutlineAction(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (enabled) Accent else Soft,
            contentColor = if (enabled) Card else Muted,
            disabledContainerColor = Soft,
            disabledContentColor = Muted
        ),
        border = null
    ) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SettingsScreen(state: AppUiState, actions: AppViewModel, openImport: () -> Unit) {
    var mainKey by remember(state.settings) { mutableStateOf(state.settings.main.apiKey) }
    var mainUrl by remember(state.settings) { mutableStateOf(state.settings.main.baseUrl) }
    var mainModel by remember(state.settings) { mutableStateOf(state.settings.main.model) }
    var separate by remember(state.settings) { mutableStateOf(state.settings.useSeparateVision) }
    var visionKey by remember(state.settings) { mutableStateOf(state.settings.vision.apiKey) }
    var visionUrl by remember(state.settings) { mutableStateOf(state.settings.vision.baseUrl) }
    var visionModel by remember(state.settings) { mutableStateOf(state.settings.vision.model) }
    var dailyReviewLimit by remember(state.settings) { mutableStateOf(state.settings.dailyReviewLimit) }
    var confirmClearFavorites by remember { mutableStateOf(false) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 18.dp)
    ) {
        item { SettingsHeader(state.settings.configured) }
        item {
            SettingsPanel(title = "主模型", subtitle = "用于解题、追问和复习卡生成") {
                ThinField("API Key", mainKey, { mainKey = it }, "sk-...")
                ThinField("API 地址", mainUrl, { mainUrl = it }, "https://api.deepseek.com/v1")
                ThinField("模型名称", mainModel, { mainModel = it }, "deepseek-chat")
                OutlineAction("保存设置", Modifier.fillMaxWidth()) {
                    actions.saveSettings(
                        state.settings.copy(
                            main = ApiProfile(mainKey.trim(), mainUrl.trim(), mainModel.trim()),
                            useSeparateVision = separate,
                            vision = ApiProfile(visionKey.trim(), visionUrl.trim(), visionModel.trim()),
                            dailyReviewLimit = dailyReviewLimit
                        )
                    )
                }
            }
        }
        item {
            SettingsPanel(title = "视觉识别", subtitle = "可单独配置 OCR/图片理解接口") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Soft, RoundedCornerShape(16.dp))
                        .border(1.dp, Line, RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("单独配置视觉模型", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("关闭时沿用主 API", color = Muted, fontSize = 12.sp)
                    }
                    Switch(checked = separate, onCheckedChange = { separate = it })
                }
                if (separate) {
                    Spacer(Modifier.height(14.dp))
                    ThinField("视觉 API Key", visionKey, { visionKey = it }, "留空则使用主 API Key")
                    ThinField("视觉 API 地址", visionUrl, { visionUrl = it }, "https://api.siliconflow.cn/v1")
                    ThinField("视觉模型", visionModel, { visionModel = it }, "Qwen/Qwen2.5-VL-32B-Instruct")
                    VisionModelHint(visionModel, visionUrl)
                } else {
                    VisionModelHint(mainModel, mainUrl)
                }
            }
        }
        item {
            SettingsPanel(title = "复习设置", subtitle = "控制每次点击开始复习时进入的到期卡片数量") {
                Text("每日最多复习 $dailyReviewLimit 张", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 20, 30, 50).forEach { limit ->
                        ReviewLimitChip(
                            value = limit,
                            selected = dailyReviewLimit == limit,
                            modifier = Modifier.weight(1f)
                        ) {
                            dailyReviewLimit = limit
                            actions.saveSettings(
                                state.settings.copy(
                                    main = ApiProfile(mainKey.trim(), mainUrl.trim(), mainModel.trim()),
                                    useSeparateVision = separate,
                                    vision = ApiProfile(visionKey.trim(), visionUrl.trim(), visionModel.trim()),
                                    dailyReviewLimit = limit
                                )
                            )
                        }
                    }
                }
            }
        }
        item {
            SettingsPanel(title = "题库导入", subtitle = "把本地资料写入 Room 数据库") {
                Text("支持 .md / .txt / .json / .jsonl。导入后会参与本地检索和复习资料生成。", color = Muted, fontSize = 13.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(14.dp))
                OutlineAction("选择文件导入", Modifier.fillMaxWidth(), onClick = openImport)
            }
        }
        item {
            SettingsPanel(title = "收藏夹管理", subtitle = "只清空 App 内收藏与复习资料，不影响题库、历年真题文件或历史对话") {
                Text(
                    "清空后，收藏夹列表和今日复习队列会归零；后台导入的历年考研数学题库仍然保留。",
                    color = Muted,
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .background(Danger.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                        .border(1.dp, Danger.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                        .clickable { confirmClearFavorites = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text("清空收藏夹", color = Danger, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (confirmClearFavorites) {
        AlertDialog(
            onDismissRequest = { confirmClearFavorites = false },
            containerColor = Card,
            title = { Text("确认清空收藏夹？", color = Ink, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "这会删除当前收藏夹里的收藏/复习资料，但不会删除历年考研数学题库文件、题库数据和历史对话。",
                    color = Muted,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearFavorites = false
                    actions.clearFavorites()
                }) {
                    Text("确认清空", color = Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearFavorites = false }) {
                    Text("取消", color = Accent)
                }
            }
        )
    }
}

@Composable
private fun VisionModelHint(model: String, baseUrl: String) {
    val warning = visionModelWarning(model, baseUrl)
    val text = warning ?: "图片 OCR 推荐使用 mimo-v2.5、mimo-v2-omni 或 Qwen2.5-VL 等多模态模型。"
    val color = if (warning == null) Muted else Danger
    Box(
        Modifier
            .fillMaxWidth()
            .background(if (warning == null) Soft else Danger.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .border(1.dp, if (warning == null) Line else Danger.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(text, color = color, fontSize = 12.sp, lineHeight = 18.sp)
    }
}

private fun visionModelWarning(model: String, baseUrl: String): String? {
    val value = "${model.lowercase()} ${baseUrl.lowercase()}"
    return when {
        "mimo-v2.5-pro" in value || "mimo-v2-pro" in value || "mimo-v2-flash" in value ->
            "当前填写的 MiMo 模型偏文本/推理，不适合作为图片 OCR。请改用 mimo-v2.5 或 mimo-v2-omni。"
        "deepseek" in value ->
            "DeepSeek 通常是文本模型，不能直接识别图片。建议开启单独视觉模型并填写 mimo-v2.5。"
        else -> null
    }
}

@Composable
private fun ReviewLimitChip(
    value: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(42.dp)
            .background(if (selected) AccentSoft else Soft, RoundedCornerShape(12.dp))
            .border(
                1.dp,
                if (selected) Accent.copy(alpha = 0.42f) else Line,
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text("${value}张", color = if (selected) Accent else Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SettingsHeader(configured: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Card, RoundedCornerShape(24.dp))
            .border(1.dp, Line, RoundedCornerShape(24.dp))
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("设置", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("模型接口、视觉识别和题库导入", color = Muted, fontSize = 13.sp)
        }
        Box(
            Modifier
                .background(AccentSoft, RoundedCornerShape(50))
                .border(1.dp, Accent.copy(alpha = 0.18f), RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(if (configured) "已配置" else "待配置", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SettingsPanel(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Card, RoundedCornerShape(22.dp))
            .border(1.dp, Line, RoundedCornerShape(22.dp))
            .padding(18.dp)
    ) {
        Text(title, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        content()
    }
}
