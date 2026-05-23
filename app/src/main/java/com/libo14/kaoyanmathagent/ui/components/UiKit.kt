package com.libo14.kaoyanmathagent.ui.components

import android.net.Uri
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.libo14.kaoyanmathagent.ui.Tab

val Paper = Color(0xFFF8FAFC)
val Ink = Color(0xFF0F172A)
val Muted = Color(0xFF64748B)
val Line = Color(0xFFE2E8F0)
val Card = Color(0xFFFFFFFF)
val Soft = Color(0xFFF1F5F9)
val Accent = Color(0xFF4F46E5)
val AccentSoft = Color(0xFFE0E7FF)
val Good = Color(0xFF059669)
val Warn = Color(0xFFD97706)
val Danger = Color(0xFFDC2626)

@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Card, RoundedCornerShape(18.dp))
            .border(1.dp, Line, RoundedCornerShape(18.dp))
            .padding(padding),
        content = content
    )
}

@Composable
fun Chip(
    text: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    tone: Color = Accent
) {
    Box(
        modifier
            .background(if (active) tone else Soft, RoundedCornerShape(50))
            .border(1.dp, if (active) tone else Line, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text,
            color = if (active) Card else Muted,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun OutlineAction(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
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
fun SmallButton(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 7.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink)
    ) {
        Text(text, fontSize = 13.sp)
    }
}

@Composable
fun ReadingAction(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)) {
        Text(text, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ThinField(label: String, value: String, onValue: (String) -> Unit, placeholder: String) {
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
fun FilledSendButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (enabled) Accent else Soft,
            contentColor = if (enabled) Card else Muted,
            disabledContainerColor = Soft,
            disabledContentColor = Muted
        ),
        border = null
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SelectedImageThumbnail(uri: Uri?, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    if (uri == null) return
    Box(
        modifier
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
                    scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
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
fun CameraAttachButton(onCamera: () -> Unit, onGallery: () -> Unit, modifier: Modifier = Modifier) {
    var showPicker by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(54.dp)
            .background(Card, RoundedCornerShape(16.dp))
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .clickable { showPicker = true },
        contentAlignment = Alignment.Center
    ) {
        CameraGlyph()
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
fun CameraGlyph() {
    Box(Modifier.width(30.dp).height(24.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-1).dp)
                .width(12.dp)
                .height(5.dp)
                .background(Card, RoundedCornerShape(2.dp))
                .border(1.dp, Ink.copy(alpha = 0.85f), RoundedCornerShape(2.dp))
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .width(28.dp)
                .height(20.dp)
                .border(1.6.dp, Ink.copy(alpha = 0.9f), RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(8.dp).border(1.4.dp, Ink.copy(alpha = 0.9f), CircleShape))
        }
    }
}

@Composable
fun BottomNav(current: Tab, onTab: (Tab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 8.dp)
            .background(Card, RoundedCornerShape(24.dp))
            .border(1.dp, Line, RoundedCornerShape(24.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        NavItem("对话", Tab.Study, current, onTab, Modifier.weight(1f))
        NavItem("收藏夹", Tab.Hub, current, onTab, Modifier.weight(1f))
        NavItem("设置", Tab.Settings, current, onTab, Modifier.weight(1f))
    }
}

@Composable
private fun NavItem(label: String, tab: Tab, current: Tab, onTab: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val selected = current == tab
    Row(
        modifier
            .height(42.dp)
            .background(if (selected) AccentSoft else Color.Transparent, RoundedCornerShape(18.dp))
            .clickable { onTab(tab) }
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(7.dp)
                .background(if (selected) Accent else Muted.copy(alpha = 0.32f), CircleShape)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            color = if (selected) Accent else Muted,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
fun CenterEmpty(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = Muted, fontSize = 14.sp)
    }
}
