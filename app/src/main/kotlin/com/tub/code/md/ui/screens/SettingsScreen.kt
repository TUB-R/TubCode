package com.tub.code.md.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tub.code.md.AppSettings
import com.tub.code.md.ImportResult
import com.tub.code.md.CustomPrompt
import com.tub.code.md.utils.SourceMergeUtils
import com.tub.code.md.utils.AboutBannerCache
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
    onExportConfig: (android.net.Uri, (String) -> Unit) -> Unit = { _, _ -> },
    onImportConfig: (android.net.Uri, (ImportResult) -> Unit) -> Unit = { _, _ -> },
    onAddCustomPrompt: (String, String) -> Unit = { _, _ -> },
    onRemoveCustomPrompt: (String) -> Unit = {},
    onSelectCustomPrompt: (String) -> Unit = {},
    onCancelImport: () -> Unit = {},
    onResetAppData: (Uri?) -> Unit = {},
    onUpdateCustomPrompt: (String, String, String) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    var showAddPromptDialog by remember { mutableStateOf(false) }
    var promptToDelete by remember { mutableStateOf<CustomPrompt?>(null) }
    var previewCustomPromptId by remember { mutableStateOf<String?>(null) }
    var editingPrompt by remember { mutableStateOf<CustomPrompt?>(null) }
    var showEditPromptDialog by remember { mutableStateOf(false) }
    var pendingImportResult by remember { mutableStateOf<ImportResult?>(null) }
    var showImportBackupDialog by remember { mutableStateOf(false) }
    var showImportResetConfirmDialog by remember { mutableStateOf(false) }
    var backupForResetInProgress by remember { mutableStateOf(false) }
    var pendingImportConfigUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var showAndroidEnableDialog by remember { mutableStateOf(false) }
    var showAndroidDisableDialog by remember { mutableStateOf(false) }

    val exportConfigLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val wasBackupForReset = backupForResetInProgress
            backupForResetInProgress = false
            onExportConfig(uri) { msg ->
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                if (wasBackupForReset && msg.startsWith("配置已导出")) {
                    showImportResetConfirmDialog = true
                }
            }
        } else if (backupForResetInProgress) {
            backupForResetInProgress = false
        }
    }
    val importConfigLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            pendingImportConfigUri = uri
            showImportBackupDialog = true
        }
    }

    var showPathDialog by remember { mutableStateOf(false) }
    var showAddRuleDialog by remember { mutableStateOf(false) }
    var showSummaryDialog by remember { mutableStateOf(false) }
    var showPromptDialog by remember { mutableStateOf(false) }
    var showPromptPreviewDialog by remember { mutableStateOf(false) }
    var previewPromptMode by remember { mutableStateOf("TUB_PY") }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var ruleToDelete by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var showBuiltinSoft by remember { mutableStateOf(false) }
    var showBuiltinHard by remember { mutableStateOf(false) }

    var showInvalidPromptPathDialog by remember { mutableStateOf(false) }
    var invalidPathValue by remember { mutableStateOf("") }
    var showFileTreePreviewDialog by remember { mutableStateOf(false) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var feedbackContent by remember { mutableStateOf("") }
    var feedbackEmail by remember { mutableStateOf("") }
    if (showFeedbackDialog) {
        val fbCtx = LocalContext.current
        AlertDialog(
            onDismissRequest = { showFeedbackDialog = false },
            title = { Text("应用反馈") },
            text = {
                Column {
                    OutlinedTextField(
                        value = feedbackContent,
                        onValueChange = { feedbackContent = it },
                        label = { Text("反馈内容") },
                        placeholder = { Text("说说遇到的问题或建议") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                        maxLines = 6
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = feedbackEmail,
                        onValueChange = { feedbackEmail = it },
                        label = { Text("你的邮箱（可选）") },
                        placeholder = { Text("方便回复你") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = feedbackContent.isNotBlank(),
                    onClick = {
                        val emailText = feedbackEmail.trim().ifBlank { "对方未留回执邮箱（无法回复）" }
                        val contentText = "【TUB_Code 应用反馈】\n\n" +
                            "反馈内容：\n" + feedbackContent.trim() + "\n\n" +
                            "反馈人邮箱：" + emailText + "\n" +
                            "应用版本：TUB_Code v" + appVersionName(fbCtx)
                        val url = "https://tubr.uuk.pp.ua/services/mail/?" +
                            "subject=" + android.net.Uri.encode("TUB_Code 应用反馈") +
                            "&content=" + android.net.Uri.encode(contentText) +
                            "&html=0"
                        showFeedbackDialog = false
                        feedbackContent = ""
                        feedbackEmail = ""
                        try {
                            fbCtx.startActivity(
                                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                            )
                        } catch (e: Exception) {
                            // 没有浏览器时忽略
                        }
                    }
                ) { Text("发送") }
            },
            dismissButton = {
                TextButton(onClick = { showFeedbackDialog = false }) { Text("取消") }
            }
        )
    }
    var showTubAppNotice by remember { mutableStateOf(false) }
    if (showTubAppNotice) {
        val noticeCtx = LocalContext.current
        AlertDialog(
            onDismissRequest = { showTubAppNotice = false },
            title = { Text("TUB_APP 暂未开放") },
            text = {
                Column {
                    Text("提示词正在研究，可以先使用 TUB_PY。", fontSize = 14.sp, lineHeight = 20.sp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("好想法反馈 ", fontSize = 14.sp)
                        Text(
                            "3952564365@qq.com",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.primary,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier.clickable {
                                try {
                                    noticeCtx.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_SENDTO,
                                            android.net.Uri.parse("mailto:3952564365@qq.com")
                                        )
                                    )
                                } catch (e: Exception) {
                                    // 没有邮件客户端时忽略
                                }
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTubAppNotice = false }) { Text("确定") }
            }
        )
    }
    var showFormatHelpDialog by remember { mutableStateOf(false) }
    if (showFormatHelpDialog) {
        AlertDialog(
            onDismissRequest = { showFormatHelpDialog = false },
            title = { Text("输出格式怎么选？") },
            text = {
                Column {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold)) { append("MARKDOWN") }
                            append("（推荐首选）：AI 解析效果最好的格式，日常优先选它。")
                        },
                        fontSize = 13.sp, lineHeight = 19.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold)) { append("TXT") }
                            append(" 纯文本：不带任何格式符号，兼容性最好。分享时找不到你想要的 AI 应用？说明对方只认纯文本——换成 TXT 再分享，它就能出现。")
                        },
                        fontSize = 13.sp, lineHeight = 19.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold)) { append("XML") }
                            append("：用标签表达结构、无歧义，代码里的 # 、 - 等符号不会干扰 AI 解析；平时用 MARKDOWN 即可，AI 总把内容解析乱时再试它。")
                        },
                        fontSize = 13.sp, lineHeight = 19.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showFormatHelpDialog = false }) { Text("我知道了") }
            }
        )
    }
    var showModeHelpDialog by remember { mutableStateOf(false) }
    if (showModeHelpDialog) {
        AlertDialog(
            onDismissRequest = { showModeHelpDialog = false },
            title = { Text("输出模式怎么选？") },
            text = {
                Column {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold)) { append("仅目录") }
                            append("：只生成文件目录树，速度最快，不含任何代码内容。")
                        },
                        fontSize = 13.sp, lineHeight = 19.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold)) { append("项目配置") }
                            append("：只提取平台核心配置文件，让 AI 了解项目结构和配置。")
                        },
                        fontSize = 13.sp, lineHeight = 19.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold)) { append("完整导出") }
                            append("：目录树 + 全部纯文本代码，AI 上下文最全；文件多时体积大、速度慢。")
                        },
                        fontSize = 13.sp, lineHeight = 19.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showModeHelpDialog = false }) { Text("我知道了") }
            }
        )
    }
    
    val scrollState = rememberScrollState()


    var tempPath by remember { mutableStateOf(settings.outputPath) }
    LaunchedEffect(settings.outputPath) { tempPath = settings.outputPath }

    val infiniteTransition = rememberInfiniteTransition(label = "arrow")
    val bounceOffset by infiniteTransition.animateFloat(
        initialValue = 0f, targetValue = 10f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ), label = "bounce"
    )

    val promptModeColor = when (settings.promptMode) {
        "TUB_GD" -> Color(0xFFF44336)
        "TUB_APP" -> Color(0xFF9C27B0)
        "TUB_PY" -> Color(0xFF009688)
        "CUSTOM" -> Color(0xFF2196F3)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    }
    
    val promptModeText = when (settings.promptMode) {
        "NONE" -> "不注入（纯净模式）"
        "TUB_GD" -> "TUB_GD"
        "TUB_APP" -> "TUB_APP"
        "TUB_PY" -> "TUB_PY"
        "CUSTOM" -> settings.customPrompts.find { it.id == settings.selectedCustomPromptId }?.title ?: "自定义提示词（未选择）"
        else -> "未选择"
    }

    val previewModeTitle = when (previewPromptMode) {
        "NONE" -> "不注入"
        "TUB_GD" -> "TUB_GD"
        "TUB_APP" -> "TUB_APP"
        "TUB_PY" -> "TUB_PY"
        "CUSTOM" -> "自定义提示词"
        else -> previewPromptMode
    }

    if (showImportBackupDialog) {
        AlertDialog(
            onDismissRequest = { showImportBackupDialog = false; pendingImportConfigUri = null },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFFF9800)) },
            title = { Text("需要备份当前配置吗？") },
            text = {
                Column {
                    Text(
                        "导入配置会先彻底清空当前 App 数据（设置、历史记录、自定义提示词、不再提醒状态、缓存和应用内部文件），然后进入引导页并自动导入刚选择的配置文件。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "建议先备份当前配置；不备份也可以直接继续。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showImportBackupDialog = false
                    backupForResetInProgress = true
                    val ts = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(java.util.Date())
                    exportConfigLauncher.launch("TUB_Code_Config_$ts.json")
                }) { Text("备份当前配置") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showImportBackupDialog = false
                    showImportResetConfirmDialog = true
                }) { Text("不备份，继续", color = MaterialTheme.colorScheme.error) }
            }
        )
    }

    if (showImportResetConfirmDialog) {
        var confirmCountdown by remember { mutableStateOf(4) }
        LaunchedEffect(Unit) {
            for (left in 3 downTo 0) {
                delay(1000L)
                confirmCountdown = left
            }
        }
        AlertDialog(
            onDismissRequest = { showImportResetConfirmDialog = false },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("确认清空数据并导入配置？") },
            text = {
                Column {
                    Text(
                        "将彻底恢复出厂状态：不再提醒公告、横幅链接缓存、历史记录、应用内部导出的文件、自定义提示词和所有设置都会清空，然后进入引导页自动导入刚选择的配置文件。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        if (confirmCountdown > 0) "${confirmCountdown} 秒后可以确认" else " ",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = confirmCountdown == 0,
                    onClick = {
                        val configUri = pendingImportConfigUri
                        showImportResetConfirmDialog = false
                        pendingImportConfigUri = null
                        pendingImportResult = null
                        onResetAppData(configUri)
                    }
                ) { Text("确认清空") }
            },
            dismissButton = {
                TextButton(onClick = { showImportResetConfirmDialog = false }) { Text("取消") }
            }
        )
    }

    if (pendingImportResult != null) {
        val r = pendingImportResult!!
        val hasFailure = r.failedItems.isNotEmpty()
        val fullyFailed = r.successItems.isEmpty() && hasFailure
        val allGood = !hasFailure && r.versionMatch && r.warningItems.isEmpty()
        AlertDialog(
            onDismissRequest = { /* 强制二选一 */ },
            icon = {
                Icon(
                    if (allGood) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = when {
                        allGood -> Color(0xFF4CAF50)
                        fullyFailed -> MaterialTheme.colorScheme.error
                        !r.versionMatch -> Color(0xFFFF9800)
                        hasFailure -> Color(0xFFFF9800)
                        else -> Color(0xFF4CAF50)
                    }
                )
            },
            title = {
                Text(
                    when {
                        fullyFailed -> "导入失败 [${r.successCount}/${r.totalCount}]"
                        hasFailure -> "部分导入成功 [${r.successCount}/${r.totalCount}]"
                        else -> "导入完成 [${r.successCount}/${r.totalCount}]"
                    }
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    // 版本状态
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (r.versionMatch) Icons.Default.CheckCircle else Icons.Default.Warning,
                            contentDescription = null,
                            tint = if (r.versionMatch) Color(0xFF4CAF50) else Color(0xFFFF9800),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (r.versionMatch) "版本匹配：v${r.currentVersion}"
                            else "版本不同：配置 v${r.configVersion} · 当前 v${r.currentVersion}（已自动兼容转换）",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 17.sp,
                            color = if (r.versionMatch) Color(0xFF4CAF50) else Color(0xFFE65100)
                        )
                    }

                    // 成功项
                    if (r.successItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        r.successItems.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF4CAF50).copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                                    .padding(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF4CAF50),
                                    modifier = Modifier.size(15.dp).padding(top = 1.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    item,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = Color(0xFF2E7D32)
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }

                    // 兼容提示 / 警告
                    if (r.warningItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        r.warningItems.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFFFF9800).copy(alpha = 0.1f), RoundedCornerShape(6.dp))
                                    .padding(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = Color(0xFFFF9800),
                                    modifier = Modifier.size(15.dp).padding(top = 1.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    item,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = Color(0xFFE65100)
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }

                    if (r.failedItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        r.failedItems.forEach { item ->
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(
                                    Icons.Default.Cancel,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(15.dp).padding(top = 2.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "失败 $item",
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }

                    // 完全失败提示
                    if (r.successItems.isEmpty() && r.failedItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "没有任何内容成功解析，建议撤销并重新选择配置文件。",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "如不满意，可点「撤销」回到导入前的设置和历史记录。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImportResult = null
                }) { Text("保留") }
            },
            dismissButton = {
                TextButton(onClick = {
                    onCancelImport()
                    pendingImportResult = null
                    Toast.makeText(context, "已回滚到导入前状态", Toast.LENGTH_SHORT).show()
                }) { Text("撤销", color = MaterialTheme.colorScheme.error) }
            }
        )
    }

    if (showInvalidPromptPathDialog) {
        AlertDialog(
            onDismissRequest = { showInvalidPromptPathDialog = false },
            icon = { Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("无效的文件路径") },
            text = {
                Column {
                    Text("仅支持 .txt 或 .md 格式的提示词文件。", fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "你输入的路径：\n$invalidPathValue",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("输入框已自动清空，请重新填写。", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                }
            },
            confirmButton = {
                TextButton(onClick = { showInvalidPromptPathDialog = false }) { Text("知道了") }
            }
        )
    }

    if (showPathDialog) {
        var useInternal by remember(showPathDialog) {
            mutableStateOf(settings.outputPath == "APP_INTERNAL_STORAGE")
        }
        var localPath by remember(showPathDialog) {
            mutableStateOf(
                if (settings.outputPath == "APP_INTERNAL_STORAGE") "/storage/emulated/0/Documents/"
                else settings.outputPath
            )
        }
        AlertDialog(
            onDismissRequest = { showPathDialog = false },
            title = { Text("修改导出路径") },
            text = {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { useInternal = false }
                            .padding(vertical = 8.dp)
                    ) {
                        RadioButton(selected = !useInternal, onClick = { useInternal = false })
                        Column(modifier = Modifier.padding(start = 8.dp)) {
                            Text("外部存储", fontWeight = FontWeight.Bold)
                            Text(
                                "保存到公共目录，可自由访问",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { useInternal = true }
                            .padding(vertical = 8.dp)
                    ) {
                        RadioButton(selected = useInternal, onClick = { useInternal = true })
                        Column(modifier = Modifier.padding(start = 8.dp)) {
                            Text("应用内部", fontWeight = FontWeight.Bold)
                            Text(
                                "无需权限，卸载会删除",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                            )
                        }
                    }
                    if (!useInternal) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = localPath,
                            onValueChange = { localPath = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("路径") }
                        )
                    } else {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "文件会保存在 App 专属目录，无需任何权限。注意：卸载 App 或清除数据会一并删除这些文件。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            lineHeight = 18.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val finalPath = if (useInternal) "APP_INTERNAL_STORAGE" else localPath
                    onUpdateSettings { it.copy(outputPath = finalPath) }
                    tempPath = finalPath
                    showPathDialog = false
                    Toast.makeText(context, "路径已保存", Toast.LENGTH_SHORT).show()
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showPathDialog = false }) { Text("取消") }
            }
        )
    }

    if (showDeleteConfirmDialog && ruleToDelete != null) {
        val (rule, isHard) = ruleToDelete!!
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text("确认删除") },
            text = { Text("是否删除${if (isHard) "重排除" else "软排除"}规则：\n$rule ？") },
            confirmButton = {
                TextButton(onClick = {
                    if (isHard) onUpdateSettings { it.copy(hardExcludeRules = it.hardExcludeRules - rule) }
                    else onUpdateSettings { it.copy(softExcludeRules = it.softExcludeRules - rule) }
                    showDeleteConfirmDialog = false
                    ruleToDelete = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false; ruleToDelete = null }) { Text("取消") }
            }
        )
    }

    if (showFileTreePreviewDialog) {
        AlertDialog(
            onDismissRequest = { showFileTreePreviewDialog = false },
            title = { Text("文件树预览") },
            text = {
                Column {
                    Text(
                        "完整导出前先展示文件树，可临时排除文件 / 目录（仅对本次生效）。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    val previewOptions = listOf(
                        Triple("ASK", "每次询问", "每次完整导出时弹出询问是否预览"),
                        Triple("ON", "开启", "完整导出前自动进入预览界面"),
                        Triple("OFF", "关闭", "完整导出前不展示预览，直接合并")
                    )
                    previewOptions.forEach { (value, title, desc) ->
                        val selected = if (value == "ON") {
                            settings.fileTreePreviewMode != "ASK" && settings.fileTreePreviewMode != "OFF"
                        } else {
                            settings.fileTreePreviewMode == value
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selected,
                                    onClick = {
                                        onUpdateSettings { s -> s.copy(fileTreePreviewMode = value) }
                                        showFileTreePreviewDialog = false
                                    }
                                )
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    title,
                                    fontSize = 15.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    desc,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFileTreePreviewDialog = false }) { Text("取消") }
            }
        )
    }

    if (showAddPromptDialog) {
        var newTitle by remember { mutableStateOf("") }
        var newContent by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddPromptDialog = false },
            title = { Text("添加提示词") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("标题") },
                        placeholder = { Text("例如：我的 Godot 开发规范") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = newContent,
                        onValueChange = { newContent = it },
                        label = { Text("提示词内容") },
                        placeholder = { Text("在这里粘贴或输入提示词内容...") },
                        minLines = 8,
                        maxLines = 15,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "添加后会出现在提示词列表末尾，带「自定义」标签，可随时删除。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newContent.isBlank()) {
                            Toast.makeText(context, "提示词内容不能为空", Toast.LENGTH_SHORT).show()
                        } else {
                            onAddCustomPrompt(newTitle, newContent)
                            Toast.makeText(context, "已添加提示词", Toast.LENGTH_SHORT).show()
                            showAddPromptDialog = false
                        }
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showAddPromptDialog = false }) { Text("取消") }
            }
        )
    }

    if (promptToDelete != null) {
        val target = promptToDelete!!
        AlertDialog(
            onDismissRequest = { promptToDelete = null },
            title = { Text("删除提示词") },
            text = { Text("确定删除「${target.title}」吗？此操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    onRemoveCustomPrompt(target.id)
                    promptToDelete = null
                    Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { promptToDelete = null }) { Text("取消") }
            }
        )
    }

    if (showEditPromptDialog && editingPrompt != null) {
        val editing = editingPrompt!!
        var editTitle by remember(editing.id) { mutableStateOf(editing.title) }
        var editContent by remember(editing.id) { mutableStateOf(editing.content) }
        AlertDialog(
            onDismissRequest = { showEditPromptDialog = false; editingPrompt = null },
            title = { Text("编辑提示词") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = { Text("标题") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = editContent,
                        onValueChange = { editContent = it },
                        label = { Text("提示词内容") },
                        minLines = 8,
                        maxLines = 15,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            onRemoveCustomPrompt(editing.id)
                            showEditPromptDialog = false
                            editingPrompt = null
                            Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("删除此提示词", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (editContent.isBlank()) {
                        Toast.makeText(context, "提示词内容不能为空", Toast.LENGTH_SHORT).show()
                    } else {
                        onUpdateCustomPrompt(editing.id, editTitle, editContent)
                        showEditPromptDialog = false
                        editingPrompt = null
                        Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("保存", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showEditPromptDialog = false
                    editingPrompt = null
                }) { Text("取消") }
            }
        )
    }

    if (showAddRuleDialog) {
        var extInput by remember { mutableStateOf("") }
        var isHardMode by remember { mutableStateOf(false) }
        
        AlertDialog(
            onDismissRequest = { showAddRuleDialog = false },
            title = { Text("添加自定义过滤规则") },
            text = {
                Column {
                    Text("语法提示：\n• 文件夹请以 / 结尾，如 场景/ 或 .godot/\n• 支持中文及常规符号，不能包含空格或特殊字符\n• 支持批量输入，换行或英文逗号 , 分隔均可", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = extInput, 
                        onValueChange = { extInput = it }, 
                        placeholder = { Text("例如:\nbuild/\n.log\n场景/") }, 
                        singleLine = false,
                        minLines = 3,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Text("选择过滤类型：", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { isHardMode = false }) {
                        RadioButton(selected = !isHardMode, onClick = { isHardMode = false })
                        Column(modifier = Modifier.padding(start = 8.dp)) {
                            Text("软排除 (推荐)", fontWeight = FontWeight.Bold)
                            Text("保留路径，但省略文件内容", fontSize = 12.sp, color = Color.Gray)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { isHardMode = true }) {
                        RadioButton(selected = isHardMode, onClick = { isHardMode = true })
                        Column(modifier = Modifier.padding(start = 8.dp)) {
                            Text("重排除", fontWeight = FontWeight.Bold)
                            Text("彻底隐藏，连路径也不显示", fontSize = 12.sp, color = Color.Gray)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val lines = extInput.split("\n", ",").map { it.trim() }.filter { it.isNotEmpty() }
                    if (lines.isEmpty()) {
                        showAddRuleDialog = false
                        return@TextButton
                    }

                    val illegalChars = "\\:*?\"<>|"
                    val existingHard = settings.hardExcludeRules
                    val existingSoft = settings.softExcludeRules

                    val validRules = mutableListOf<String>()
                    val skippedCount = intArrayOf(0)

                    lines.forEach { rule ->
                        val isDirectory = rule.endsWith("/")
                        val cleanRule = if (isDirectory) rule.dropLast(1) else rule

                        when {
                            cleanRule.isEmpty() -> skippedCount[0]++
                            cleanRule.startsWith("/") -> skippedCount[0]++
                            cleanRule.any { it in illegalChars } -> skippedCount[0]++
                            cleanRule.contains(" ") -> skippedCount[0]++
                            else -> {
                                val existsInHard = if (isDirectory) existingHard.any { it.removeSuffix("/") == cleanRule } else existingHard.contains(cleanRule)
                                val existsInSoft = if (isDirectory) existingSoft.any { it.removeSuffix("/") == cleanRule } else existingSoft.contains(cleanRule)

                                if (existsInHard || existsInSoft || validRules.contains(rule)) {
                                    skippedCount[0]++
                                } else {
                                    validRules.add(rule)
                                }
                            }
                        }
                    }

                    if (validRules.isEmpty()) {
                        Toast.makeText(context, "没有可添加的有效规则", Toast.LENGTH_SHORT).show()
                    } else {
                        if (isHardMode) {
                            onUpdateSettings { it.copy(hardExcludeRules = it.hardExcludeRules + validRules) }
                        } else {
                            onUpdateSettings { it.copy(softExcludeRules = it.softExcludeRules + validRules) }
                        }
                        if (skippedCount[0] > 0) {
                            Toast.makeText(context, "已添加 ${validRules.size} 条，跳过 ${skippedCount[0]} 条无效/重复规则", Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(context, "已添加 ${validRules.size} 条规则", Toast.LENGTH_SHORT).show()
                        }
                        showAddRuleDialog = false
                    }
                }) { Text("添加") }
            },
            dismissButton = { TextButton(onClick = { showAddRuleDialog = false }) { Text("取消") } }
        )
    }

    if (showPromptDialog) {
        val noneMode = listOf(
            PromptModeOption("NONE", "不注入", "完全不注入提示词，仅输出目录结构与代码内容。", MaterialTheme.colorScheme.onSurface)
        )
        val godotModes = listOf(
            PromptModeOption("TUB_GD", "TUB_GD", "Godot 项目：注入简短提示，AI 输出 Python 脚本修改项目。", Color(0xFFF44336)),
            PromptModeOption("TUB_APP", "TUB_APP", "Android 项目：注入简短提示，AI 输出 Python 脚本修改项目。", Color(0xFF9C27B0)),
            PromptModeOption("TUB_PY", "TUB_PY", "任意项目：注入简短提示，AI 输出 Python 脚本修改项目。", Color(0xFF009688))
        )
        val otherModes = emptyList<PromptModeOption>()
        AlertDialog(
            onDismissRequest = { showPromptDialog = false },
            title = { Text("选择 AI 提示词模式") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    noneMode.forEach { option ->
                        val isSelected = (settings.promptMode == option.id)
                        Row(
                            modifier = Modifier.fillMaxWidth().selectable(selected = isSelected, onClick = {
                                onUpdateSettings { it.copy(promptMode = option.id) }
                                showPromptDialog = false
                            }).padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected, 
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = option.color)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = option.title, 
                                        color = if (isSelected) option.color else MaterialTheme.colorScheme.onSurface, 
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 15.sp
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clickable {
                                                previewPromptMode = option.id
                                                previewCustomPromptId = null
                                                showPromptPreviewDialog = true
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.Visibility,
                                            contentDescription = "预览提示词",
                                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = option.desc,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                "默认提示词",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )
                    godotModes.forEach { option ->
                        val isSelected = (settings.promptMode == option.id)
                        Row(
                            modifier = Modifier.fillMaxWidth().selectable(selected = isSelected, onClick = {
                                if (option.id == "TUB_APP") {
                                    showPromptDialog = false
                                    showTubAppNotice = true
                                } else {
                                    onUpdateSettings { it.copy(promptMode = option.id) }
                                    showPromptDialog = false
                                }
                            }).padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected, 
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = option.color)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = option.title, 
                                        color = if (isSelected) option.color else MaterialTheme.colorScheme.onSurface, 
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 15.sp
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clickable {
                                                previewPromptMode = option.id
                                                previewCustomPromptId = null
                                                showPromptPreviewDialog = true
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.Visibility,
                                            contentDescription = "预览提示词",
                                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = option.desc,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                    otherModes.forEach { option ->
                        val isSelected = (settings.promptMode == option.id)
                        Row(
                            modifier = Modifier.fillMaxWidth().selectable(selected = isSelected, onClick = {
                                onUpdateSettings { it.copy(promptMode = option.id) }
                                showPromptDialog = false
                            }).padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected, 
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = option.color)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = option.title, 
                                        color = if (isSelected) option.color else MaterialTheme.colorScheme.onSurface, 
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 15.sp
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clickable {
                                                previewPromptMode = option.id
                                                previewCustomPromptId = null
                                                showPromptPreviewDialog = true
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.Visibility,
                                            contentDescription = "预览提示词",
                                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = option.desc,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                    
                    if (settings.customPrompts.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "我的提示词",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                        settings.customPrompts.forEach { cp ->
                            val isSelected = (settings.promptMode == "CUSTOM" && settings.selectedCustomPromptId == cp.id)
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .selectable(
                                        selected = isSelected,
                                        onClick = {
                                            onSelectCustomPrompt(cp.id)
                                            showPromptDialog = false
                                        }
                                    )
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = null,
                                    colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF2196F3))
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            cp.title,
                                            fontSize = 14.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isSelected) Color(0xFF2196F3) else MaterialTheme.colorScheme.onSurface
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .background(Color(0xFF2196F3).copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                "自定义",
                                                fontSize = 10.sp,
                                                color = Color(0xFF2196F3),
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        previewCustomPromptId = cp.id
                                        previewPromptMode = "CUSTOM"
                                        showPromptPreviewDialog = true
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Visibility,
                                        contentDescription = "预览",
                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        editingPrompt = cp
                                        showEditPromptDialog = true
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = "编辑",
                                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { promptToDelete = cp },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "删除",
                                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            showPromptDialog = false
                            showAddPromptDialog = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("添加提示词")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPromptDialog = false }) { Text("取消") } }
        )
    }

    if (showPromptPreviewDialog) {
        val previewText = remember(previewPromptMode, previewCustomPromptId, settings.customPrompts, settings.selectedCustomPromptId) {
            if (previewCustomPromptId != null) {
                val cp = settings.customPrompts.find { it.id == previewCustomPromptId }
                SourceMergeUtils.buildPrompt(
                    "CUSTOM", "4.x", context,
                    customPromptContent = cp?.content ?: "",
                    customPromptTitle = cp?.title ?: "",
                )
            } else {
                val selectedPrompt = settings.customPrompts.find { it.id == settings.selectedCustomPromptId }
                SourceMergeUtils.buildPrompt(
                    previewPromptMode, "4.x", context,
                    customPromptContent = selectedPrompt?.content ?: "",
                    customPromptTitle = selectedPrompt?.title ?: "",
                )
            }
        }
        AlertDialog(
            onDismissRequest = { showPromptPreviewDialog = false },
            title = {
                val displayTitle = if (previewCustomPromptId != null) {
                    val cp = settings.customPrompts.find { it.id == previewCustomPromptId }
                    "自定义提示词预览 · ${cp?.title ?: "未命名"}"
                } else {
                    "提示词预览 · $previewModeTitle"
                }
                Text(displayTitle)
            },
            text = {
                SelectionContainer {
                    Text(
                        previewText,
                        modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 18.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Prompt", previewText))
                    Toast.makeText(context, "提示词已复制", Toast.LENGTH_SHORT).show()
                }) { Text("复制") }
            },
            dismissButton = {
                TextButton(onClick = { showPromptPreviewDialog = false }) { Text("返回") }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { focusManager.clearFocus() })
            }
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scrollState).padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 80.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onBackground) }
                Text("设置", color = MaterialTheme.colorScheme.onBackground, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
            }

            SectionTitle("外观", Icons.Default.Palette)
            SegmentedControl(
                options = listOf("跟随系统", "浅色", "深色"),
                selectedIndex = settings.themeMode,
                onSelected = { onUpdateSettings { s -> s.copy(themeMode = it) } },
                icons = listOf(Icons.Default.Settings, Icons.Default.WbSunny, Icons.Default.NightsStay)
            )
            Spacer(modifier = Modifier.height(24.dp))

            SectionTitle("导出路径", Icons.Default.Folder)
            Card(
                modifier = Modifier.fillMaxWidth().clickable { tempPath = settings.outputPath; showPathDialog = true },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary.copy(alpha=0.2f), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("输出文件夹", color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            if (settings.outputPath == "APP_INTERNAL_STORAGE") "应用内部处理" else settings.outputPath, 
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { 
                        onUpdateSettings { it.copy(outputPath = "/storage/emulated/0/Documents/") }
                        tempPath = "/storage/emulated/0/Documents/"
                        Toast.makeText(context, "已恢复默认路径", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "恢复默认", tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f), modifier = Modifier.size(20.dp))
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                Icon(Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("输出格式", color = MaterialTheme.colorScheme.onBackground, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "怎么选？",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 12.sp,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier
                        .clickable { showFormatHelpDialog = true }
                        .padding(start = 2.dp)
                )
            }
            SegmentedControl(
                options = listOf("TXT 纯文本", "MARKDOWN", "XML"),
                selectedIndex = when(settings.format) { "TXT" -> 0; "MARKDOWN" -> 1; "XML" -> 2; else -> 1 },
                onSelected = { onUpdateSettings { s -> s.copy(format = when(it) { 0 -> "TXT"; 1 -> "MARKDOWN"; else -> "XML" }) } }
            )
            Spacer(modifier = Modifier.height(24.dp))

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("输出模式", color = MaterialTheme.colorScheme.onBackground, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "怎么选？",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 12.sp,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier
                        .clickable { showModeHelpDialog = true }
                        .padding(start = 2.dp)
                )
            }
            SegmentedControl(
                options = listOf("仅目录", "项目配置", "完整导出"),
                selectedIndex = when(settings.exportMode) { "DIR_ONLY" -> 0; "PROJECT_CONFIG" -> 1; "FULL_EXPORT" -> 2; else -> 0 },
                onSelected = { 
                    val m = when(it) { 0 -> "DIR_ONLY"; 1 -> "PROJECT_CONFIG"; else -> "FULL_EXPORT" }
                    onUpdateSettings { s -> s.copy(exportMode = m) } 
                }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = when(settings.exportMode) {
                    "DIR_ONLY" -> "仅生成完整的文件目录树，不包含任何代码内容。"
                    "PROJECT_CONFIG" -> "仅提取平台核心配置文件。"
                    else -> "生成完整目录树及所有纯文本代码内容。"
                },
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 4.dp)
            )

            if (settings.exportMode == "PROJECT_CONFIG") {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    "配置平台",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                )
                SegmentedControl(
                    options = listOf("Godot", "App"),
                    selectedIndex = if (settings.configPlatform == "APP") 1 else 0,
                    onSelected = { onUpdateSettings { s -> s.copy(configPlatform = if (it == 1) "APP" else "GODOT") } },
                    icons = listOf(Icons.Default.Gamepad, Icons.Default.PhoneAndroid)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (settings.configPlatform == "APP") {
                        "提取 build.gradle / settings.gradle / AndroidManifest.xml / gradle.properties 等 Android 配置文件。"
                    } else {
                        "提取 project.godot / *.cfg 等 Godot 配置文件。"
                    },
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("全局占用显示", color = MaterialTheme.colorScheme.onBackground)
                    Text("关闭时，仅软排除和超限的文件显示大小", color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), fontSize = 12.sp)
                }
                Switch(
                    checked = settings.showGlobalFileSize,
                    onCheckedChange = { onUpdateSettings { s -> s.copy(showGlobalFileSize = it) } }
                )
            }
if (settings.exportMode != "FULL_EXPORT") {

                Spacer(modifier = Modifier.height(16.dp))

                Row(

                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(16.dp),

                    verticalAlignment = Alignment.CenterVertically,

                    horizontalArrangement = Arrangement.SpaceBetween

                ) {

                    Column(modifier = Modifier.weight(1f)) {

                        Text("探索提示词", color = MaterialTheme.colorScheme.onBackground)

                        Text("在文档末尾注入简短提示：AI 输出 Python 脚本自行获取相关文件（单次不超过 40000 字符），你运行后把输出复制回来。", color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), fontSize = 12.sp, lineHeight = 17.sp)

                    }

                    Switch(

                        checked = settings.explorePrompt,

                        onCheckedChange = { onUpdateSettings { s -> s.copy(explorePrompt = it) } }

                    )

                }
}

            if (settings.exportMode == "FULL_EXPORT") {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).clickable { showPromptDialog = true }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI 创作提示词模式", color = MaterialTheme.colorScheme.onBackground)
                        Text(text = promptModeText, color = promptModeColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha=0.3f))
                }

    

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("文件大小上限", color = MaterialTheme.colorScheme.onBackground)
                        Text("仅对文件夹项目扫描生效，多文件合并不受限", color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), fontSize = 12.sp)
                    }
                    var sizeText by remember { mutableStateOf(settings.maxFileSizeKb.toString()) }
                    var sizeHasFocused by remember { mutableStateOf(false) }
                    LaunchedEffect(settings.maxFileSizeKb) {
                        sizeText = settings.maxFileSizeKb.toString()
                    }
                    OutlinedTextField(
                        value = sizeText,
                        onValueChange = { sizeText = it.filter { c -> c.isDigit() } },
                        modifier = Modifier.width(100.dp).onFocusChanged { focusState ->
                            if (focusState.isFocused) {
                                sizeHasFocused = true
                            } else if (sizeHasFocused) {
                                val newVal = sizeText.toIntOrNull()
                                if (newVal != null && newVal > 0) {
                                    val clamped = newVal.coerceIn(1, 10240)
                                    if (clamped != newVal) {
                                        Toast.makeText(context, "文件大小已限制在 1~10240 KB", Toast.LENGTH_SHORT).show()
                                    }
                                    sizeText = clamped.toString()
                                    onUpdateSettings { s -> s.copy(maxFileSizeKb = clamped) }
                                } else {
                                    sizeText = settings.maxFileSizeKb.toString()
                                }
                            }
                        },
                        singleLine = true,
                        suffix = { Text("KB", fontSize = 12.sp) }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("历史储存数量", color = MaterialTheme.colorScheme.onBackground)
                        Text("历史记录储存的数量修改超出储存会自动清理旧的", color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), fontSize = 12.sp)
                    }
                    var historyCountText by remember { mutableStateOf(settings.maxHistoryCount.toString()) }
                    var historyHasFocused by remember { mutableStateOf(false) }
                    LaunchedEffect(settings.maxHistoryCount) {
                        historyCountText = settings.maxHistoryCount.toString()
                    }
                    OutlinedTextField(
                        value = historyCountText,
                        onValueChange = { newVal ->
                            historyCountText = newVal.filter { it.isDigit() }
                        },
                        modifier = Modifier.width(100.dp).onFocusChanged { focusState ->
                            if (focusState.isFocused) {
                                historyHasFocused = true
                            } else if (historyHasFocused) {
                                val newVal = historyCountText.toIntOrNull()
                                if (newVal != null && newVal > 0) {
                                    val clamped = newVal.coerceIn(1, 1000)
                                    if (clamped != newVal) {
                                        Toast.makeText(context, "历史数量已限制在 1~1000 条", Toast.LENGTH_SHORT).show()
                                    }
                                    historyCountText = clamped.toString()
                                    onUpdateSettings { s -> s.copy(maxHistoryCount = clamped) }
                                } else {
                                    historyCountText = settings.maxHistoryCount.toString()
                                }
                            }
                        },
                        singleLine = true,
                        suffix = { Text("条", fontSize = 12.sp) }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                        .clickable { showFileTreePreviewDialog = true }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("文件树预览", color = MaterialTheme.colorScheme.onBackground)
                        Text(
                            text = when (settings.fileTreePreviewMode) {
                                "ASK" -> "每次询问"
                                "OFF" -> "关闭"
                                else -> "开启"
                            },
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            fontSize = 12.sp
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))

            SectionTitle("排除规则", Icons.Default.FilterAlt)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {

                    // 内置默认规则（匹配默认映射表）在收起时隐藏，展开后显示；其余用户规则始终显示
                    val softRulesAll = settings.softExcludeRules
                    val builtinSoftRules = softRulesAll.filter { r ->
                        val key = if (r.startsWith(".")) r.lowercase() else "." + r.lowercase()
                        SourceMergeUtils.DEFAULT_SOFT_EXTS.contains(key)
                    }
                    val customSoftRules = softRulesAll - builtinSoftRules.toSet()

                    Text("软排除 (保留路径，省略内容)", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    FlowRow(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BuiltinRulesToggleChip(
                            expanded = showBuiltinSoft,
                            text = if (showBuiltinSoft) "收起默认软排除" else "展开默认软排除",
                            isHard = false,
                            onClick = { showBuiltinSoft = !showBuiltinSoft }
                        )
                        if (showBuiltinSoft) {
                            builtinSoftRules.forEach { ext ->
                                ExcludeRuleChip(label = ext, isHard = false) {
                                    ruleToDelete = Pair(ext, false); showDeleteConfirmDialog = true
                                }
                            }
                            Text("&&", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), modifier = Modifier.padding(horizontal = 2.dp))
                        }
                        customSoftRules.forEach { ext ->
                            ExcludeRuleChip(label = ext, isHard = false) {
                                ruleToDelete = Pair(ext, false); showDeleteConfirmDialog = true
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    val hardRulesAll = settings.hardExcludeRules
                    val builtinHardRules = hardRulesAll.filter { r ->
                        r.removeSuffix("/") in SourceMergeUtils.DEFAULT_HARD_DIRS
                    }
                    val customHardRules = hardRulesAll - builtinHardRules.toSet()

                    Text("重排除 (彻底隐藏)", color = MaterialTheme.colorScheme.error, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    FlowRow(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BuiltinRulesToggleChip(
                            expanded = showBuiltinHard,
                            text = if (showBuiltinHard) "收起默认重排除" else "展开默认重排除",
                            isHard = true,
                            onClick = { showBuiltinHard = !showBuiltinHard }
                        )
                        if (showBuiltinHard) {
                            builtinHardRules.forEach { ext ->
                                ExcludeRuleChip(label = ext, isHard = true) {
                                    ruleToDelete = Pair(ext, true); showDeleteConfirmDialog = true
                                }
                            }
                            Text("&&", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), modifier = Modifier.padding(horizontal = 2.dp))
                        }
                        customHardRules.forEach { ext ->
                            ExcludeRuleChip(label = ext, isHard = true) {
                                ruleToDelete = Pair(ext, true); showDeleteConfirmDialog = true
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    OutlinedButton(
                        onClick = { showAddRuleDialog = true }, 
                        modifier = Modifier.fillMaxWidth(), 
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("添加新的排除规则")
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            SectionTitle("配置管理", Icons.Default.Settings)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "将当前所有设置与历史记录导出为 JSON 配置文件，可用于备份或在其他设备上恢复。",
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = {
                                val ts = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(java.util.Date())
                                exportConfigLauncher.launch("TUB_Code_Config_$ts.json")
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("导出配置")
                        }
                        OutlinedButton(
                            onClick = { importConfigLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("导入配置")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                SectionTitle("关于", Icons.Default.Info)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val appVersion = remember { appVersionName(context) }
                    val banner by produceState<ImageBitmap?>(initialValue = null) {
                        value = AboutBannerCache.load(context.applicationContext)
                    }
                    Box(modifier = Modifier.fillMaxWidth().height(260.dp).clickable {
                        try {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://github.com/TUB-R/TubCode")
                                )
                            )
                        } catch (e: Exception) { }
                    }) {
                        // 背景图铺满整张卡片；还没拿到图片时显示半透明背景 + 占位粗体文字
                        if (banner != null) {
                            Image(
                                bitmap = banner!!,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "正在获取图片喵～",
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                            // 顶部居中：图标在左，应用名 + 版本在右
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(top = 20.dp, start = 16.dp, end = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    modifier = Modifier
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                        .clickable {
                                            try {
                                                context.startActivity(
                                                    android.content.Intent(
                                                        android.content.Intent.ACTION_VIEW,
                                                        android.net.Uri.parse("https://github.com/TUB-R/TubCode")
                                                    )
                                                )
                                            } catch (e: Exception) { }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        ">/<",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 32.sp,
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = 36.sp
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text("TUB_Code_md", color = MaterialTheme.colorScheme.onSurface, fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 24.sp)
                                        Text(if (appVersion.isBlank()) "" else "v$appVersion", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), fontSize = 12.sp, lineHeight = 16.sp)
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            // 底部毛玻璃半透区：一行 by TUB-R + 仓库 + 应用反馈
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("by TUB-R", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    "Github仓库",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    textDecoration = TextDecoration.Underline,
                                    modifier = Modifier.clickable {
                                        try {
                                            context.startActivity(
                                                android.content.Intent(
                                                    android.content.Intent.ACTION_VIEW,
                                                    android.net.Uri.parse("https://github.com/TUB-R/TubCode")
                                                )
                                            )
                                        } catch (e: Exception) { }
                                    }
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    "应用反馈",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    textDecoration = TextDecoration.Underline,
                                    modifier = Modifier.clickable { showFeedbackDialog = true }
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(32.dp))
        }

        if (scrollState.canScrollForward) {
            Box(
                modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 32.dp, end = 24.dp).offset(y = bounceOffset.dp)
                    .shadow(8.dp, CircleShape).background(MaterialTheme.colorScheme.primary, CircleShape).size(48.dp)
                    .clickable { scope.launch { scrollState.animateScrollTo(scrollState.maxValue) } },
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = Icons.Default.KeyboardArrowDown, contentDescription = "滑动到底部", tint = Color.White, modifier = Modifier.size(32.dp))
            }
        }
    }
}


@Composable
private fun ExcludeRuleChip(label: String, isHard: Boolean, onClick: () -> Unit) {
    val color = if (isHard) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    InputChip(
        selected = false,
        onClick = onClick,
        label = { Text(label, fontSize = 12.sp) },
        colors = InputChipDefaults.inputChipColors(
            containerColor = color.copy(alpha = 0.1f),
            labelColor = color
        ),
        trailingIcon = { Icon(Icons.Default.Close, contentDescription = "删除", modifier = Modifier.size(14.dp), tint = color) }
    )
}

@Composable
private fun BuiltinRulesToggleChip(expanded: Boolean, text: String, isHard: Boolean, onClick: () -> Unit) {
    val color = if (isHard) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    InputChip(
        selected = false,
        onClick = onClick,
        label = { Text(text, fontSize = 12.sp) },
        colors = InputChipDefaults.inputChipColors(
            containerColor = color.copy(alpha = 0.05f),
            labelColor = color
        ),
        trailingIcon = {
            Icon(
                Icons.Default.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.size(18.dp).rotate(if (expanded) -90f else 0f),
                tint = color
            )
        }
    )
}

private fun appVersionName(context: android.content.Context): String {
    return try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }
}

private data class PromptModeOption(val id: String, val title: String, val desc: String, val color: Color)
