package com.tub.code.md.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.tub.code.md.AppSettings
import com.tub.code.md.MainViewModel
import com.tub.code.md.ImportResult

@Composable
fun OnboardingScreen(
    settings: AppSettings,
    autoImportUri: Uri? = null,
    onConsumeAutoImportUri: () -> Unit = {},
    onImportConfig: (Uri, (ImportResult) -> Unit) -> Unit,
    onCancelImport: () -> Unit,
    onComplete: (path: String, preferredMode: String, keepImportedPromptMode: Boolean) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity

    var selectedMode by remember { mutableStateOf<String?>(null) }
    var tempPath by remember {
        mutableStateOf(
            if (settings.outputPath == "APP_INTERNAL_STORAGE") "/storage/emulated/0/Documents/"
            else settings.outputPath
        )
    }
    var importResult by remember { mutableStateOf<ImportResult?>(null) }
    var showImportResultDialog by remember { mutableStateOf(false) }
    var showImportHowToUndoDialog by remember { mutableStateOf(false) }
    var showPathDialog by remember { mutableStateOf(false) }
    var showAndroidEnableDialog by remember { mutableStateOf(false) }
    var showAndroidDisableDialog by remember { mutableStateOf(false) }
    var hasPermission by remember { mutableStateOf(checkStoragePermission(context)) }

    DisposableEffect(activity) {
        if (activity == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission = checkStoragePermission(context)
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(importResult, settings.outputPath) {
        if (importResult != null) {
            if (settings.outputPath == "APP_INTERNAL_STORAGE") {
                selectedMode = "internal"
            } else if (settings.outputPath.isNotBlank()) {
                selectedMode = "external"
                tempPath = settings.outputPath
            }
        } else {
            // 未导入/撤销配置时回到未选择状态，避免残留上一份配置的模式和路径
            selectedMode = null
            tempPath = if (settings.outputPath == "APP_INTERNAL_STORAGE") "/storage/emulated/0/Documents/"
            else settings.outputPath
        }
    }

    val startConfigImport: (Uri) -> Unit = { uri ->
        onImportConfig(uri) { result ->
            importResult = result
            showImportResultDialog = true
        }
    }

    // 恢复出厂后从设置页传过来的配置文件，自动送入引导页导入流程；送达后清掉 ViewModel 里保存的引用
    LaunchedEffect(autoImportUri) {
        val uri = autoImportUri ?: return@LaunchedEffect
        startConfigImport(uri)
        onConsumeAutoImportUri()
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            startConfigImport(uri)
        }
    }

    fun openPermissionSettings() {
        com.tub.code.md.utils.openStoragePermissionSettings(context)

    }

    if (showImportResultDialog && importResult != null) {
        val r = importResult!!
        val hasFailure = r.failedItems.isNotEmpty()
        val fullyFailed = r.successItems.isEmpty() && hasFailure
        val allGood = !hasFailure && r.versionMatch && r.warningItems.isEmpty()
        AlertDialog(
            onDismissRequest = { showImportResultDialog = false },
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
                            else "版本不同：配置 v${r.configVersion} · 当前 v${r.currentVersion}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 17.sp,
                            color = if (r.versionMatch) Color(0xFF4CAF50) else Color(0xFFE65100)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "成功 ${r.successCount} 项，失败 ${r.failedItems.size} 项（共 ${r.totalCount} 项）",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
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
                                Text(item, fontSize = 12.sp, lineHeight = 17.sp, color = Color(0xFF2E7D32))
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }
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
                                Text(item, fontSize = 12.sp, lineHeight = 17.sp, color = Color(0xFFE65100))
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }
                    if (r.failedItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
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
                    if (r.successItems.isEmpty() && r.failedItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "没有任何内容成功解析，建议撤销并重新选择配置文件。",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showImportResultDialog = false }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showImportResultDialog = false
                    showImportHowToUndoDialog = true
                }) { Text("怎么撤销") }
            }
        )
    }

    if (showImportHowToUndoDialog) {
        AlertDialog(
            onDismissRequest = { showImportHowToUndoDialog = false },
            title = { Text("怎么撤销？") },
            text = {
                Text(
                    "在应用设置内，导入备份的配置，或者清理应用数据，然后重新进入引导页导入备份的配置。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showImportHowToUndoDialog = false }) { Text("确定") }
            }
        )
    }

    if (showPathDialog) {
        AlertDialog(
            onDismissRequest = { showPathDialog = false },
            title = { Text("修改导出路径") },
            text = {
                OutlinedTextField(
                    value = tempPath,
                    onValueChange = { tempPath = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = { showPathDialog = false }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showPathDialog = false }) { Text("取消") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(32.dp))

        Box(
            modifier = Modifier.size(96.dp).background(
                Brush.linearGradient(listOf(Color(0xFFD4E157), Color(0xFF8BC34A))),
                CircleShape
            ),
            contentAlignment = Alignment.Center
        ) {
            Text(">/<", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            "欢迎使用 TUB_Code",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            "开始前，请先选择存储方式",
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
        )

        Spacer(modifier = Modifier.height(32.dp))

        Row(
            modifier = Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(8.dp)
        ) {
            ModeOption(
                title = "外部存储",
                desc = "文件保存到公共目录，可自由访问",
                selected = selectedMode == "external",
                onClick = { selectedMode = "external" },
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            ModeOption(
                title = "应用内部",
                desc = "无需权限，文件保存在 App 私有目录",
                selected = selectedMode == "internal",
                onClick = { selectedMode = "internal" },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (selectedMode == "external") {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "导出路径",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tempPath,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = { showPathDialog = true }) { Text("修改") }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (hasPermission) Icons.Default.CheckCircle else Icons.Default.Cancel,
                            contentDescription = null,
                            tint = if (hasPermission) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (hasPermission) "存储权限：已授予" else "存储权限：未授予",
                            fontSize = 13.sp,
                            color = if (hasPermission) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                        )
                    }
                    if (!hasPermission) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { openPermissionSettings() },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("去授权", fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        if (selectedMode == "internal") {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF4CAF50),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "应用内部存储",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "文件会保存在 App 专属目录，无需任何权限。注意：卸载 App 或清除数据会一并删除这些文件，建议定期分享或导出备份。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        lineHeight = 18.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // 配置导入区
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Download,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "导入配置",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    if (importResult == null) {
                        Text(
                            "未选择",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                        )
                    } else {
                        val r = importResult!!
                        Text(
                            "导入成功 [${r.successCount}/${r.totalCount}]",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (r.failedItems.isEmpty() && r.versionMatch)
                                Color(0xFF4CAF50) else Color(0xFFFF9800)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (importResult == null) {
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("选择配置文件", fontSize = 13.sp)
                    }
                } else {
                    val r = importResult!!
                    Column {
                        if (!r.versionMatch) {
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = Color(0xFFFF9800),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "版本不匹配：配置 v${r.configVersion}，当前 v${r.currentVersion}。配置可能来自其他版本，个别项目可能无法加载。",
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = Color(0xFFE65100)
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }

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
                                    modifier = Modifier.size(14.dp).padding(top = 1.dp)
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

                        r.failedItems.forEach { item ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.Cancel,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "失败 $item",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.error,
                                    lineHeight = 17.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        if (r.successItems.isEmpty() && r.failedItems.isNotEmpty()) {
                            Text(
                                "没有任何内容成功解析，建议取消并重新选择配置文件。",
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        TextButton(
                            onClick = {
                                showImportResultDialog = false
                                onCancelImport()
                                importResult = null
                            },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("取消配置", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        Button(
            onClick = {
                val mode = selectedMode ?: return@Button
                val path = if (mode == "internal") "APP_INTERNAL_STORAGE" else tempPath
                onComplete(path, settings.preferredMode, importResult != null && importResult!!.successCount > 0)
            },
            enabled = selectedMode != null,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                if (selectedMode == null) "请先选择存储方式" else "开始使用",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ModeOption(
    title: String,
    desc: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent
        ),
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                desc,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                textAlign = TextAlign.Center,
                lineHeight = 16.sp
            )
        }
    }
}

private fun checkStoragePermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }
}
