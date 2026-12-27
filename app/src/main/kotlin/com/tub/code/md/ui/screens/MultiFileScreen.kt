package com.tub.code.md.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tub.code.md.SelectedFile
import com.tub.code.md.AppSettings

@Composable
fun MultiFileScreen(
    pendingFiles: List<SelectedFile>,
    settings: AppSettings,
    onAddFile: (Uri) -> Unit,
    onRemoveFile: (SelectedFile) -> Unit,
    onClearAll: () -> Unit,
    onToggleSoftExcluded: (SelectedFile) -> Unit,
    onStartMerge: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { onAddFile(it) }
    }

    var showForceIncludeConfirm by remember { mutableStateOf(false) }
    val overriddenFiles = pendingFiles.filter { it.defaultSoftExcluded && !it.softExcluded }

    if (showForceIncludeConfirm) {
        AlertDialog(
            onDismissRequest = { /* 包含原始内容确认：避免误触丢失已选文件处理流程，需明确返回修改或仍然包含 */ },
            title = { Text("确认包含原始内容？") },
            text = {
                Column {
                    Text(
                        "你手动取消了 ${overriddenFiles.size} 个默认软排除文件的排除规则：",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
                                RoundedCornerShape(8.dp)
                            )
                            .padding(10.dp)
                            .heightIn(max = 200.dp)
                    ) {
                        LazyColumn {
                            items(overriddenFiles, key = { it.uri.toString() }) { f ->
                                Text(
                                    "· ${f.name}",
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        "这些文件原本被软排除规则排除（如 .png / .mp3 等）。继续合并会包含它们的原始字节内容，可能导致乱码、体积膨胀。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "确认要包含这些文件吗？",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showForceIncludeConfirm = false
                    onStartMerge()
                }) {
                    Text(
                        "仍然包含并导出",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showForceIncludeConfirm = false }) {
                    Text("返回修改")
                }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp)) {
        // 顶部栏
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onBackground) }
            Text("多文件合并", color = MaterialTheme.colorScheme.onBackground, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp).weight(1f))
            if (pendingFiles.isNotEmpty()) {
                TextButton(onClick = onClearAll) {
                    Text("清空全部", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        // 提示文字
        Text(
            "多文件合并与文件夹扫描为两个独立工具。眼睛 = 软排除（保留路径、省略内容）；再次点击 = 强制包含。",
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            fontSize = 11.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(start = 48.dp, bottom = 12.dp, end = 16.dp)
        )

        // 列表区
        if (pendingFiles.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("列表为空，请点击下方添加文件", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                items(pendingFiles, key = { it.uri.toString() }) { file ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                file.name,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (file.softExcluded) {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            SoftEyeButton(
                                active = file.softExcluded,
                                onClick = { onToggleSoftExcluded(file) }
                            )
                            IconButton(onClick = { onRemoveFile(file) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "移除", tint = Color.Gray, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 底部设置区
        Column(
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp)).padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(settings.outputPath, color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(modifier = Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha=0.2f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                    Text(settings.format, color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val displayText = if (settings.showGlobalFileSize) {
                    "生效设置: 全局占用显示 · 排除规则已应用"
                } else {
                    "生效设置: 排除规则已应用"
                }
                Text(
                    displayText,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    fontSize = 11.sp
                )
                IconButton(onClick = onNavigateToSettings, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Settings, contentDescription = "设置", tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 按钮
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = { launcher.launch(arrayOf("*/*")) },
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("继续添加")
            }
            Button(
                onClick = {
                    if (overriddenFiles.isNotEmpty()) {
                        showForceIncludeConfirm = true
                    } else {
                        onStartMerge()
                    }
                },
                enabled = pendingFiles.isNotEmpty(),
                modifier = Modifier.weight(1f).height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("开始合并", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SoftEyeButton(active: Boolean, onClick: () -> Unit) {
    val base = MaterialTheme.colorScheme.onSurface
    val tint = if (active) Color(0xFFF9A825) else base.copy(alpha = 0.55f)
    Box(
        modifier = Modifier.size(32.dp).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Default.Visibility,
            contentDescription = if (active) "软排除" else "强制包含",
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        if (active) {
            Canvas(modifier = Modifier.size(20.dp)) {
                drawLine(
                    color = Color(0xFFF9A825),
                    start = Offset(size.width * 0.1f, size.height * 0.1f),
                    end = Offset(size.width * 0.9f, size.height * 0.9f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
