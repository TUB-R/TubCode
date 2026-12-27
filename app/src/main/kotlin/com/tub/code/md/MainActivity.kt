package com.tub.code.md

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.tub.code.md.ui.screens.HomeScreen
import com.tub.code.md.ui.screens.ResultScreen
import com.tub.code.md.ui.screens.MultiFileScreen
import com.tub.code.md.ui.screens.SettingsScreen
import com.tub.code.md.utils.AboutBannerCache
import com.tub.code.md.ui.screens.OnboardingScreen
import com.tub.code.md.ui.screens.PermissionFixScreen
import com.tub.code.md.ui.theme.AppTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.text.style.TextAlign

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val viewModel = ViewModelProvider(this)[MainViewModel::class.java]
        viewModel.init(applicationContext)

        setContent {
            val context = androidx.compose.ui.platform.LocalContext.current
            androidx.compose.runtime.LaunchedEffect(Unit) {
                viewModel.errorMessage.collect { msg ->
                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
                }
            }
            val settings by viewModel.settings.collectAsState()
            val pendingOnboardingConfigUri by viewModel.pendingOnboardingConfigUri.collectAsState()

            // Bug 3：引导完成后检测权限，没权限直接跳权限修复页
            LaunchedEffect(settings.onboardingCompleted) {
                if (settings.onboardingCompleted && settings.outputPath != "APP_INTERNAL_STORAGE") {
                    if (!hasStoragePermission()) {
                        viewModel.previousScreen = "home"
                        viewModel.currentScreen.value = "permission_fix"
                    }
                }
            }

            val isSystemDark = isSystemInDarkTheme()
            val darkTheme = when(settings.themeMode) {
                1 -> false
                2 -> true
                else -> isSystemDark
            }

            var showPermissionDialog by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                viewModel.showPermissionError.collect {
                    showPermissionDialog = true
                }
            }

            if (showPermissionDialog) {
                AlertDialog(
                    onDismissRequest = { showPermissionDialog = false },
                    title = { Text("创建文件失败") },
                    text = { Text("写入文件时发生错误，可能是没有授予存储权限，或系统限制了写入操作。") },
                    confirmButton = {
                        TextButton(onClick = { showPermissionDialog = false }) { Text("确定") }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            showPermissionDialog = false
                            viewModel.previousScreen = viewModel.currentScreen.value
                            viewModel.currentScreen.value = "permission_fix"
                        }) { Text("查看修复") }
                    }
                )
            }



            // ==================== 远程弹窗 ====================
            var remotePopup by remember {
                mutableStateOf<com.tub.code.md.utils.RemotePopup.Popup?>(null)
            }
            val popupScope = rememberCoroutineScope()
            var showAnnouncementConfirm by remember { mutableStateOf(false) }
            // 统一走原来的 fetch 逻辑（含 enabled、不再提醒指纹校验及内容更新清理逻辑）
            val fetchPopupOnce: () -> Unit = {
                popupScope.launch {
                    when (val result = com.tub.code.md.utils.RemotePopup.fetch(context)) {
                        is com.tub.code.md.utils.RemotePopup.FetchResult.Show -> {
                            if (result.popup.toast.isNotBlank()) {
                                android.widget.Toast.makeText(
                                    context, result.popup.toast, android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                            remotePopup = result.popup
                        }
                        is com.tub.code.md.utils.RemotePopup.FetchResult.Skip -> {
                            if (result.message == "不再提醒-弹窗未变动") {
                                showAnnouncementConfirm = true
                            } else {
                                android.widget.Toast.makeText(
                                    context, result.message, android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                        com.tub.code.md.utils.RemotePopup.FetchResult.Silent -> {}
                    }
                }
            }
            val openAnnouncement: () -> Unit = { fetchPopupOnce() }

            // 启动时拉一次云端 popup.json：Show 就弹；Skip 用 Toast 小提示（失败 / 云端关闭 / 已不再提醒）
            // 同时一并拉取关于卡片横幅链接，链接有变化才提前下载新图到本地缓存
            LaunchedEffect(Unit) {
                launch { AboutBannerCache.refresh(context) }
                when (val result = com.tub.code.md.utils.RemotePopup.fetch(context)) {
                    is com.tub.code.md.utils.RemotePopup.FetchResult.Show -> {
                        if (result.popup.toast.isNotBlank()) {
                            android.widget.Toast.makeText(
                                context, result.popup.toast, android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                        remotePopup = result.popup
                    }
                    is com.tub.code.md.utils.RemotePopup.FetchResult.Skip -> {
                        android.widget.Toast.makeText(
                            context, result.message, android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                    com.tub.code.md.utils.RemotePopup.FetchResult.Silent -> {
                        // 云端主动关闭：不弹也不提示
                    }
                }
            }

            // 公告被设为“不再提醒”时，点击公告按钮先确认是否清除不再提醒并重新查看
            if (showAnnouncementConfirm) {
                AlertDialog(
                    onDismissRequest = { showAnnouncementConfirm = false },
                    icon = {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    title = { Text("你设置了不再提醒") },
                    text = { Text("确认查看会清理不再提醒状态，下次打开 App 会弹远程弹窗哦~") },
                    confirmButton = {
                        TextButton(onClick = {
                            showAnnouncementConfirm = false
                            com.tub.code.md.utils.RemotePopup.clearDismissed(context)
                            fetchPopupOnce()
                        }) { Text("确认查看") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showAnnouncementConfirm = false }) { Text("取消") }
                    }
                )
            }

            // 标题、正文、按钮文案与按钮动作全部由云端 popup.json 控制
            remotePopup?.let { popup ->
                // 按钮倒计时：倒计时结束前按钮不可点、弹窗也关不掉
                var countdownLeft by remember(popup.fingerprint, popup.countdownSeconds) {
                    mutableStateOf(popup.countdownSeconds)
                }
                LaunchedEffect(popup.fingerprint, popup.countdownSeconds) {
                    countdownLeft = popup.countdownSeconds
                    while (countdownLeft > 0) {
                        kotlinx.coroutines.delay(1000L)
                        countdownLeft -= 1
                    }
                }
                val locked = countdownLeft > 0
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = { if (popup.dismissible && !locked) remotePopup = null },
                    properties = androidx.compose.ui.window.DialogProperties(
                        dismissOnBackPress = popup.dismissible && !locked,
                        dismissOnClickOutside = popup.dismissible && !locked
                    )
                ) {
                    androidx.compose.material3.Surface(
                        shape = androidx.compose.material3.AlertDialogDefaults.shape,
                        color = androidx.compose.material3.AlertDialogDefaults.containerColor,
                        tonalElevation = androidx.compose.material3.AlertDialogDefaults.TonalElevation,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 8.dp)) {
                            Text(popup.title, style = MaterialTheme.typography.headlineSmall)
                            Spacer(modifier = Modifier.height(16.dp))
                            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                                Text(popup.content, fontSize = 13.sp, lineHeight = 19.sp)
                                if (popup.countdownSeconds > 0) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = if (locked) "${countdownLeft} 秒后可以操作" else " ",
                                        fontSize = 12.sp,
                                        lineHeight = 18.sp,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                popup.options.drop(1).forEach { opt ->
                                    TextButton(
                                        enabled = !locked,
                                        onClick = {
                                            performPopupOption(context, popup.fingerprint, opt)
                                            remotePopup = null
                                        }
                                    ) { Text(opt.text) }
                                }
                                popup.options.firstOrNull()?.let { opt ->
                                    TextButton(
                                        enabled = !locked,
                                        onClick = {
                                            performPopupOption(context, popup.fingerprint, opt)
                                            remotePopup = null
                                        }
                                    ) { Text(opt.text) }
                                }
                            }
                        }
                    }
                }
            }


            AppTheme(darkTheme = darkTheme) {
                Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    if (!settings.onboardingCompleted) {
                        OnboardingScreen(
                            settings = settings,
                            autoImportUri = pendingOnboardingConfigUri,
                            onConsumeAutoImportUri = { viewModel.clearPendingOnboardingConfigUri() },
                            onImportConfig = { uri, cb -> viewModel.importConfig(context, uri, cb) },
                            onCancelImport = { viewModel.cancelImport() },
                            onComplete = { path, preferredMode, keepImported ->
                                viewModel.completeOnboarding(path, preferredMode, keepImported)
                            }
                        )
                    } else {
                        AppNavigation(viewModel, onAnnouncementClick = openAnnouncement)

                        val isLoading by viewModel.isLoading.collectAsState()
                        val globalScreen by viewModel.currentScreen.collectAsState()
                        val globalPhase by viewModel.globalPhase.collectAsState()
                        val globalDetail by viewModel.globalDetail.collectAsState()
                        val globalProgress by viewModel.globalProgress.collectAsState()
                        if (isLoading && globalScreen != "file_tree_preview") {
                            // Bug 2：吞掉点击，阻止事件穿透
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.7f))
                                    .pointerInput(Unit) { detectTapGestures { } },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(horizontal = 32.dp)
                                ) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text(
                                        if (globalPhase.isNotBlank()) globalPhase else "正在处理，请稍候...",
                                        color = MaterialTheme.colorScheme.onBackground,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (globalDetail.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            globalDetail,
                                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            maxLines = 2,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    if (globalProgress.second > 0) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            "已完成 ${globalProgress.first} / ${globalProgress.second}",
                                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                                            fontSize = 13.sp
                                        )
                                        Spacer(modifier = Modifier.height(12.dp))
                                        LinearProgressIndicator(
                                            progress = {
                                                (globalProgress.first.toFloat() / globalProgress.second.toFloat()).coerceIn(0f, 1f)
                                            },
                                            modifier = Modifier.width(220.dp),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }
}

@Composable
fun AppNavigation(viewModel: MainViewModel, onAnnouncementClick: () -> Unit = {}) {
    val screen by viewModel.currentScreen.collectAsState()
    val result by viewModel.result.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val historyList by viewModel.historyList.collectAsState()
    val context = LocalContext.current
    val pendingBinary by viewModel.pendingBinaryConfirm.collectAsState()

    if (pendingBinary != null) {
        val pb = pendingBinary!!
        AlertDialog(
            onDismissRequest = { viewModel.cancelBinaryConfirm() },
            icon = {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("发现疑似二进制文件") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "扫描时发现以下文件内容疑似二进制（检测到 0x00 字节）：",
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.heightIn(max = 160.dp)) {
                        items(pb.binaryFiles) { f ->
                            Text(
                                f,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        "如果按文本强行提取，可能出现大量乱码、浪费 Token，并可能误导 AI 对项目结构的理解。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                    val extsPreview = pb.binaryFiles.mapNotNull { path ->
                        val name = path.substringAfterLast("/")
                        val dotIdx = name.lastIndexOf('.')
                        if (dotIdx > 0 && dotIdx < name.length - 1) {
                            name.substring(dotIdx).lowercase()
                        } else null
                    }.distinct()
                    if (extsPreview.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            "「一键添加」会把这些后缀加入软排除（保留路径、省略内容）并自动重新扫描：",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            for (ext in extsPreview) {
                                Box(
                                    modifier = Modifier
                                        .background(
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                            RoundedCornerShape(4.dp)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        ext,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                val extsInBtn = pb.binaryFiles.mapNotNull { path ->
                    val name = path.substringAfterLast("/")
                    val dotIdx = name.lastIndexOf('.')
                    if (dotIdx > 0 && dotIdx < name.length - 1) {
                        name.substring(dotIdx).lowercase()
                    } else null
                }.distinct()
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { viewModel.cancelBinaryConfirm() }) {
                        Text(
                            "取消",
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                        )
                    }
                    if (extsInBtn.isNotEmpty()) {
                        TextButton(onClick = { viewModel.confirmBinaryAddExclude(context) }) {
                            Text("一键添加", fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = { viewModel.confirmBinaryContinue(context) }) {
                        Text(
                            "强制提取",
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFE65100)
                        )
                    }
                }
            }
        )
    }

    BackHandler(enabled = screen != "home") {
        if (screen == "settings") {
            viewModel.currentScreen.value = viewModel.previousScreen
        } else if (screen == "permission_fix") {
            viewModel.currentScreen.value = viewModel.previousScreen
        } else if (screen == "file_tree_preview") {
            viewModel.cancelPreview()
        } else {
            viewModel.currentScreen.value = "home"
        }
    }

    when (screen) {
        "home" -> HomeScreen(
            outputPath = settings.outputPath,
            format = settings.format,
            exportMode = settings.exportMode,
            promptMode = settings.promptMode,
            customPromptPath = settings.customPromptPath,
            customPrompts = settings.customPrompts,
            selectedCustomPromptId = settings.selectedCustomPromptId,
            maxHistoryCount = settings.maxHistoryCount,
            historyList = historyList,
            onFolderSelected = { uri, ignorePrompt -> viewModel.generateFromTreeUri(context, uri, ignorePrompt) },
            onNavigateToMultiFile = { viewModel.currentScreen.value = "multi_files" },
            onHistoryItemClick = { item -> viewModel.viewHistoryItem(item) },
            onClearHistory = { callback -> viewModel.clearHistory(callback) },
            onAnnouncementClick = onAnnouncementClick,
            onNavigateToSettings = {
                viewModel.previousScreen = "home"
                viewModel.currentScreen.value = "settings"
            }
        )
        "multi_files" -> MultiFileScreen(
            pendingFiles = viewModel.pendingMultiFiles.collectAsState().value,
            settings = settings,
            onAddFile = { viewModel.addPendingMultiFile(context, it) },
            onRemoveFile = { viewModel.removePendingMultiFile(it) },
            onClearAll = { viewModel.clearPendingMultiFiles() },
            onToggleSoftExcluded = { viewModel.toggleMultiFileSoftExcluded(it) },
            onStartMerge = { viewModel.startMultiFileMerge(context) },
            onNavigateToSettings = {
                viewModel.previousScreen = "multi_files"
                viewModel.currentScreen.value = "settings"
            },
            onBack = { viewModel.currentScreen.value = "home" }
        )
        "settings" -> SettingsScreen(
            settings = settings,
            onUpdateSettings = { viewModel.updateSettings(it) },
            onBack = { viewModel.currentScreen.value = "home" },
            onExportConfig = { uri, callback -> viewModel.exportConfig(context, uri, callback) },
            onImportConfig = { uri, callback -> viewModel.importConfig(context, uri, callback) },
            onAddCustomPrompt = { title, content -> viewModel.addCustomPrompt(title, content) },
            onRemoveCustomPrompt = { id -> viewModel.removeCustomPrompt(id) },
            onSelectCustomPrompt = { id -> viewModel.selectCustomPrompt(id) },
            onUpdateCustomPrompt = { id, title, content -> viewModel.updateCustomPrompt(id, title, content) },
            onResetAppData = { uri -> viewModel.resetForFactoryImport(uri) },
            onCancelImport = { viewModel.cancelImport() }
        )
        "permission_fix" -> PermissionFixScreen(
            onBack = { viewModel.currentScreen.value = viewModel.previousScreen },
            onApplyInternal = {
                viewModel.updateSettings { it.copy(outputPath = "APP_INTERNAL_STORAGE") }
                viewModel.currentScreen.value = viewModel.previousScreen
                android.widget.Toast.makeText(context, "已切换为应用内部存储", android.widget.Toast.LENGTH_SHORT).show()
            }
        )
        "result" -> {
            if (result != null) {
                ResultScreen(
                    result = result!!,
                    onBack = { viewModel.currentScreen.value = "home" }
                )
            }
        }
        "file_tree_preview" -> {
            val tree = viewModel.previewTree.collectAsState().value
            val name = viewModel.previewProjectName.collectAsState().value
            val exporting = viewModel.previewExporting.collectAsState().value
            val progress = viewModel.previewProgress.collectAsState().value
            val loadingNodePath = viewModel.previewExpandLoading.collectAsState().value
            val exportPhase by viewModel.globalPhase.collectAsState()
            val exportDetail by viewModel.globalDetail.collectAsState()
            if (tree != null) {
                // 全局软排除要包含默认软排除（.png / .mp3 等），否则预览里的眼睛默认不带斜杠
                val effGlobalSoft = remember(settings.softExcludeRules) {
                    settings.softExcludeRules
                }
                com.tub.code.md.ui.screens.FileTreePreviewScreen(
                    projectName = name,
                    tree = tree,
                    globalSoft = effGlobalSoft,
                    globalHard = settings.hardExcludeRules,
                    isExporting = exporting,
                    progress = progress,
                    loadingNodePath = loadingNodePath,
                    exportPhase = exportPhase,
                    exportDetail = exportDetail,
                    onExpandNode = { viewModel.expandPreviewNode(it) },
                    onConfirm = { tempSoft, tempHard, forceInclude ->
                        viewModel.confirmPreview(context, tempSoft, tempHard, forceInclude)
                    },
                    onCancel = { viewModel.cancelPreview() }
                )
            }
        }
    }

    val askShown by viewModel.showPreviewAskDialog.collectAsState()
    if (askShown) {
        AlertDialog(
            onDismissRequest = { /* 强制二选一 */ },
            title = { Text("是否预览文件树？") },
            text = {
                Text(
                    "本次为完整导出。可在预览中临时排除文件 / 目录，仅对本次生效。",
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.onPreviewAskConfirm(context) }) {
                    Text("预览文件树")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.onPreviewAskSkip(context) }) {
                    Text("跳过预览")
                }
            }
        )
    }
}


/** 执行远程弹窗某个选项的动作：none 只关弹窗；url 打开浏览器；never 关掉并记住当前内容指纹 */
private fun performPopupOption(
    context: android.content.Context,
    fingerprint: String,
    option: com.tub.code.md.utils.RemotePopup.PopupOption
) {
    when (option.action) {
        com.tub.code.md.utils.RemotePopup.Action.URL -> {
            if (option.url.isNotBlank()) {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(option.url)))
                } catch (e: Exception) {
                    // 没有浏览器等情况静默忽略
                }
            }
        }
        com.tub.code.md.utils.RemotePopup.Action.NEVER -> {
            com.tub.code.md.utils.RemotePopup.markDismissed(context, fingerprint)
            android.widget.Toast.makeText(context, "已设置不再提醒", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
