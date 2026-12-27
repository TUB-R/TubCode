package com.tub.code.md

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tub.code.md.utils.AboutBannerCache
import com.tub.code.md.utils.RemotePopup
import com.tub.code.md.utils.SourceMergeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SelectedFile(
    val uri: Uri,
    val name: String,
    val softExcluded: Boolean = false,
    val defaultSoftExcluded: Boolean = false
)

data class CustomPrompt(
    val id: String,
    val title: String,
    val content: String
)

data class AppSettings(
    val themeMode: Int = 0,
    val outputPath: String = "/storage/emulated/0/Documents/",
    val format: String = "MARKDOWN",
    val exportMode: String = "DIR_ONLY",
    val promptMode: String = "TUB_PY",
    val customPromptPath: String = "",
    val softExcludeRules: Set<String> = emptySet(),
    val hardExcludeRules: Set<String> = emptySet(),
    val maxFileSizeKb: Int = 100,
    val maxHistoryCount: Int = 10,
    val showGlobalFileSize: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val customPrompts: List<CustomPrompt> = emptyList(),
    val selectedCustomPromptId: String = "",
    val androidAppMode: Boolean = false,
    val preferredMode: String = "GENERAL",
    val configPlatform: String = "GODOT",
    val fileTreePreviewMode: String = "ON",
    val explorePrompt: Boolean = true
)


data class FileTreeItem(
    val name: String,
    val relativePath: String,
    val isDir: Boolean,
    val size: Long,
    val uri: android.net.Uri? = null,
    val children: MutableList<FileTreeItem> = mutableListOf(),
    val childrenLoaded: Boolean = true
)

data class ExportResult(
    val fileName: String, val filePath: String, val charCount: Int,
    val tokenCount: Int, val lineCount: Int, val fullText: String,
    val godotVersion: String = "4.x",
    val timestamp: Long = System.currentTimeMillis()
)

data class PendingBinaryConfirm(
    val sourceType: String,
    val folderName: String,
    val content: String,
    val godotVersion: String,
    val binaryFiles: List<String>,
    val sourceUri: android.net.Uri? = null,
    val sourceFiles: List<SelectedFile>? = null,
    val promptMode: String = "NONE",
    val preparedRoot: SourceMergeUtils.FileNode? = null
)

data class ImportResult(
    val fullySuccess: Boolean,
    val versionMatch: Boolean,
    val configVersion: String,
    val currentVersion: String,
    val successItems: List<String>,
    val failedItems: List<String>,
    val warningItems: List<String> = emptyList(),
    val successCount: Int = 0,
    val totalCount: Int = 0
)

class MainViewModel : ViewModel() {
    companion object {
        val ANDROID_HARD_EXCLUDE_RULES = setOf(
            ".kotlin/", "drawable-v24/", "layout/", "mipmap-anydpi-v26/"
        )

        // 首次进入 App 的默认配置（含内置默认软/硬排除规则），也是配置项无效时的回退值
        fun defaultSettings(): AppSettings = AppSettings(
            softExcludeRules = SourceMergeUtils.DEFAULT_SOFT_EXTS,
            hardExcludeRules = SourceMergeUtils.DEFAULT_HARD_DIRS.map { "$it/" }.toSet()
        )
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var historyFile: File

    val settings = MutableStateFlow(AppSettings())
    val pendingOnboardingConfigUri = MutableStateFlow<Uri?>(null)

    fun clearPendingOnboardingConfigUri() {
        pendingOnboardingConfigUri.value = null
    }
    val currentScreen = MutableStateFlow("home")
    var previousScreen = "home"
    val result = MutableStateFlow<ExportResult?>(null)
    val historyList = MutableStateFlow<List<ExportResult>>(emptyList())
    val pendingMultiFiles = MutableStateFlow<List<SelectedFile>>(emptyList())
    val isLoading = MutableStateFlow(false)
    val globalPhase = MutableStateFlow("")
    val globalDetail = MutableStateFlow("")
    val globalProgress = MutableStateFlow(0 to 0)

    private fun setProgress(phase: String, detail: String = "", current: Int = 0, total: Int = 0) {
        globalPhase.value = phase
        globalDetail.value = detail
        globalProgress.value = current to total
    }

    private fun clearProgress() {
        globalPhase.value = ""
        globalDetail.value = ""
        globalProgress.value = 0 to 0
    }

    val errorMessage = MutableSharedFlow<String>()
    val showPermissionError = MutableSharedFlow<Unit>()
    val pendingBinaryConfirm = MutableStateFlow<PendingBinaryConfirm?>(null)
    private var preImportSettings: AppSettings? = null
    private var preImportHistory: List<ExportResult>? = null
    private var isImportDeferred: Boolean = false
    private var clearLocalStateOnOnboardingComplete: Boolean = false

    private lateinit var appContext: Context

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        appContext = context.applicationContext
        prefs = context.getSharedPreferences("TUB_GD_SETTINGS", Context.MODE_PRIVATE)
        historyFile = File(context.filesDir, "history.json")

        val softStr = prefs.getString("softExcludeRules", "") ?: ""
        var softRules = if (softStr.isBlank()) emptySet() else softStr.split(",").toSet()

        val hardStr = prefs.getString("hardExcludeRules", "") ?: ""
        var hardRules = if (hardStr.isBlank()) emptySet() else hardStr.split(",").toSet()

        // 迁移：把内置默认排除规则（DEFAULT_SOFT_EXTS / DEFAULT_HARD_DIRS）作为普通规则放进用户规则集合，
        // 之后和用户自己添加的规则完全一样，可删除、删除后不再生效；默认表仅用于设置页分组折叠显示。
        // version 0 = 老版本未迁移；1 = 0b5cf47 已迁移旧默认表；2 = 追加 Android 内置目录（.kotlin / drawable-v24 / layout / mipmap-anydpi-v26）
        val seededLegacy = prefs.getBoolean("defaultExcludeRulesSeeded", false)
        val seedVersion = prefs.getInt("defaultExcludeRulesSeedVersion", if (seededLegacy) 1 else 0)
        if (seedVersion < 2) {
            if (seedVersion == 0) {
                softRules = softRules + SourceMergeUtils.DEFAULT_SOFT_EXTS
                hardRules = hardRules + SourceMergeUtils.DEFAULT_HARD_DIRS.map { "$it/" }
            } else {
                hardRules = hardRules + setOf(".kotlin/", "drawable-v24/", "layout/", "mipmap-anydpi-v26/")
            }
            prefs.edit()
                .putString("softExcludeRules", softRules.joinToString(","))
                .putString("hardExcludeRules", hardRules.joinToString(","))
                .putBoolean("defaultExcludeRulesSeeded", true)
                .putInt("defaultExcludeRulesSeedVersion", 2)
                .apply()
        }

        val savedPath = prefs.getString("outputPath", null)
        val finalPath = if (savedPath.isNullOrBlank()) "/storage/emulated/0/Documents/" else savedPath

        var savedMode = prefs.getString("exportMode", "DIR_ONLY") ?: "DIR_ONLY"
        if (savedMode == "PROJECT_SUMMARY") {
            savedMode = "DIR_ONLY"
            prefs.edit().putString("exportMode", "DIR_ONLY").apply()
        }

        val rawPromptMode = prefs.getString("promptMode", "TUB_PY") ?: "TUB_PY"
        val loadedPromptMode = when (rawPromptMode) {
            "GENERAL", "ADVANCED", "TUB_APP", "APP_TUB" -> "TUB_PY"
            else -> rawPromptMode
        }
        // 旧值（如已停用的 TUB_APP）顺手把磁盘上的记录也修正为 TUB_PY
        if (loadedPromptMode != rawPromptMode) {
            prefs.edit().putString("promptMode", loadedPromptMode).apply()
        }

        val loadedSettings = AppSettings(
            themeMode = prefs.getInt("themeMode", 0),
            outputPath = finalPath,
            format = prefs.getString("format", "MARKDOWN") ?: "MARKDOWN",
            exportMode = savedMode,
            promptMode = loadedPromptMode,
            customPromptPath = prefs.getString("customPromptPath", "") ?: "",
            softExcludeRules = softRules,
            hardExcludeRules = hardRules,
            maxFileSizeKb = prefs.getInt("maxFileSizeKb", 100),
            maxHistoryCount = prefs.getInt("maxHistoryCount", 10),
            showGlobalFileSize = prefs.getBoolean("showGlobalFileSize", true),
            onboardingCompleted = prefs.getBoolean("onboardingCompleted", false),
            customPrompts = deserializeCustomPrompts(prefs.getString("customPrompts", "") ?: ""),
            selectedCustomPromptId = prefs.getString("selectedCustomPromptId", "") ?: "",
            androidAppMode = prefs.getBoolean("androidAppMode", false),
            preferredMode = prefs.getString("preferredMode", "GENERAL") ?: "GENERAL",
            configPlatform = prefs.getString("configPlatform", "GODOT") ?: "GODOT",
            fileTreePreviewMode = prefs.getString("fileTreePreviewMode", "ON") ?: "ON",
            explorePrompt = prefs.getBoolean("explorePrompt", true)
        )
        settings.value = loadedSettings
        loadHistory()
    }

    fun updateSettings(update: (AppSettings) -> AppSettings) {
        val newSettings = update(settings.value).let { s ->
            if (s.androidAppMode && s.hardExcludeRules.intersect(ANDROID_HARD_EXCLUDE_RULES).isEmpty()) {
                s.copy(androidAppMode = false)
            } else {
                s
            }
        }
        settings.value = newSettings
        if (::prefs.isInitialized) {
            prefs.edit().apply {
                putInt("themeMode", newSettings.themeMode)
                putString("outputPath", newSettings.outputPath)
                putString("format", newSettings.format)
                putString("exportMode", newSettings.exportMode)
                putString("promptMode", newSettings.promptMode)
                putString("customPromptPath", newSettings.customPromptPath)
                putString("softExcludeRules", newSettings.softExcludeRules.joinToString(","))
                putString("hardExcludeRules", newSettings.hardExcludeRules.joinToString(","))
                putInt("maxFileSizeKb", newSettings.maxFileSizeKb)
                putInt("maxHistoryCount", newSettings.maxHistoryCount)
                putBoolean("showGlobalFileSize", newSettings.showGlobalFileSize)
                putBoolean("onboardingCompleted", newSettings.onboardingCompleted)
                putString("customPrompts", serializeCustomPrompts(newSettings.customPrompts))
                putString("selectedCustomPromptId", newSettings.selectedCustomPromptId)
                putBoolean("androidAppMode", newSettings.androidAppMode)
                putString("preferredMode", newSettings.preferredMode)
                putString("configPlatform", newSettings.configPlatform)
                putString("fileTreePreviewMode", newSettings.fileTreePreviewMode)
                putBoolean("explorePrompt", newSettings.explorePrompt)
                apply()
            }
        }
    }

    val previewTree = MutableStateFlow<FileTreeItem?>(null)
    val previewProjectName = MutableStateFlow("")
    val showPreviewAskDialog = MutableStateFlow(false)
    val previewExporting = MutableStateFlow(false)
    val previewProgress = MutableStateFlow(0 to 0)
    val previewExpandLoading = MutableStateFlow<String?>(null)
    private var pendingTempSoft: Set<String> = emptySet()
    private var pendingTempHard: Set<String> = emptySet()
    private var pendingForceInclude: Set<String> = emptySet()
    private var previewExportActive: Boolean = false
    private var previewUri: Uri? = null
    private var previewIgnorePrompt: Boolean = false
    // 只在一次预览会话内有效（previewUri != null 时）。
    // 进入预览扫描弹窗时用户点「强制提取」会设 true；
    // 离开预览会话必须重置：cancelPreview / startPreviewScan 开头 /
    // generateFromTreeUri 非预览路径 / doGenerateFromTreeUri finally。
    private var previewSessionForceIncludeBinary: Boolean = false

    fun generateFromTreeUri(context: Context, uri: Uri, ignorePrompt: Boolean = false) {
        val cfg = settings.value
        // 非预览路径（DIR_ONLY / PROJECT_CONFIG / OFF / ASK）不继承上次预览会话的强制提取状态
        previewSessionForceIncludeBinary = false
        if (cfg.exportMode != "FULL_EXPORT") {
            doGenerateFromTreeUri(context, uri, ignorePrompt, emptySet(), emptySet())
            return
        }
        when (cfg.fileTreePreviewMode) {
            "OFF" -> doGenerateFromTreeUri(context, uri, ignorePrompt, emptySet(), emptySet())
            "ASK" -> {
                previewUri = uri
                previewIgnorePrompt = ignorePrompt
                showPreviewAskDialog.value = true
            }
            else -> startPreviewScan(context, uri, ignorePrompt)
        }
    }

    fun onPreviewAskSkip(context: Context) {
        showPreviewAskDialog.value = false
        val uri = previewUri ?: return
        doGenerateFromTreeUri(context, uri, previewIgnorePrompt, emptySet(), emptySet())
        previewUri = null
    }

    fun onPreviewAskConfirm(context: Context) {
        showPreviewAskDialog.value = false
        val uri = previewUri ?: return
        startPreviewScan(context, uri, previewIgnorePrompt)
        previewUri = null
    }

    private fun startPreviewScan(context: Context, uri: Uri, ignorePrompt: Boolean) {
        isLoading.value = true
        previewSessionForceIncludeBinary = false
        previewExportActive = false
        previewProgress.value = 0 to 0
        pendingTempSoft = emptySet()
        pendingTempHard = emptySet()
        setProgress("正在读取根目录", "准备扫描项目第一层结构")
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cfg = settings.value
                setProgress("正在读取根目录", "正在扫描项目第一层...")
                val result = SourceMergeUtils.scanStructureLazy(
                    context, uri, cfg.softExcludeRules, cfg.hardExcludeRules
                )
                if (result == null) {
                    errorMessage.emit("无法读取该文件夹")
                    return@launch
                }
                previewUri = uri
                previewIgnorePrompt = ignorePrompt
                if (result.binaryFiles.isNotEmpty()) {
                    setProgress("正在检测二进制文件", "发现 ${result.binaryFiles.size} 个疑似二进制文件")
                    pendingBinaryConfirm.value = PendingBinaryConfirm(
                        sourceType = "preview_scan",
                        folderName = result.tree.name,
                        content = "",
                        godotVersion = "",
                        binaryFiles = result.binaryFiles,
                        sourceUri = uri,
                        promptMode = cfg.promptMode
                    )
                } else {
                    previewTree.value = result.tree
                    previewProjectName.value = result.tree.name
                    previewExporting.value = false
                    currentScreen.value = "file_tree_preview"
                }
            } catch (e: Exception) {
                e.printStackTrace()
                errorMessage.emit("读取结构失败: ${e.message}")
            } finally {
                isLoading.value = false
                previewExporting.value = false
                clearProgress()
            }
        }
    }

    fun confirmPreview(context: Context, tempSoft: Set<String>, tempHard: Set<String>, forceInclude: Set<String> = emptySet()) {
        val uri = previewUri ?: return
        val ignore = previewIgnorePrompt
        pendingTempSoft = tempSoft
        pendingTempHard = tempHard
        pendingForceInclude = forceInclude
        previewExportActive = true
        previewProgress.value = 0 to 0
        previewExporting.value = true
        doGenerateFromTreeUri(context, uri, ignore, tempSoft, tempHard, forceInclude)
    }

    private suspend fun mergeFromPrepared(
        context: Context,
        pending: PendingBinaryConfirm,
        forceIncludeBinary: Boolean
    ) {
        val preparedRoot = pending.preparedRoot ?: return
        val cfg = settings.value
        val selectedPrompt = cfg.customPrompts.find { it.id == cfg.selectedCustomPromptId }
        setProgress("正在合并文件", "使用已完成扫描的结果直接合并...")
        val scanResult = SourceMergeUtils.mergePreparedScan(
            context, preparedRoot, cfg.format, cfg.exportMode, pending.promptMode,
            cfg.softExcludeRules, cfg.hardExcludeRules, cfg.maxFileSizeKb, cfg.showGlobalFileSize,
            customPromptContent = selectedPrompt?.content ?: "",
            customPromptTitle = selectedPrompt?.title ?: "",
            explorePrompt = cfg.explorePrompt,
            forceIncludeBinary = forceIncludeBinary,
            configPlatform = cfg.configPlatform,
            temporarySoftExcludes = pendingTempSoft,
            temporaryHardExcludes = pendingTempHard,
            onMergeProgress = { current, total ->
                setProgress("正在合并文件", globalDetail.value, current, total)
                if (previewExportActive) previewProgress.value = current to total
            },
            onFileStart = { currentFile ->
                setProgress("正在合并文件", currentFile,
                    globalProgress.value.first, globalProgress.value.second)
            },
            forceIncludePaths = pendingForceInclude
        )
        val saved = saveResult(context, pending.folderName, scanResult.content, pending.godotVersion)
        if (saved && pending.sourceType == "multi") {
            clearPendingMultiFiles()
        }
    }

    fun cancelPreview() {
        previewTree.value = null
        previewProjectName.value = ""
        previewExporting.value = false
        previewUri = null
        previewIgnorePrompt = false
        previewSessionForceIncludeBinary = false
        previewExportActive = false
        previewProgress.value = 0 to 0
        previewExpandLoading.value = null
        pendingTempSoft = emptySet()
        pendingTempHard = emptySet()
        pendingForceInclude = emptySet()
        currentScreen.value = "home"
    }

    fun expandPreviewNode(relPath: String) {
        val root = previewTree.value ?: return
        val node = findNodeByPath(root, relPath) ?: return
        if (!node.isDir || node.childrenLoaded) return
        if (previewExpandLoading.value == relPath) return
        val rootUri = previewUri ?: return
        if (!::appContext.isInitialized) return

        previewExpandLoading.value = relPath
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cfg = settings.value
                val result = SourceMergeUtils.scanChildrenOf(
                    appContext, rootUri, node.relativePath, cfg.softExcludeRules, cfg.hardExcludeRules
                )
                if (result == null) {
                    errorMessage.emit("无法读取该目录")
                    return@launch
                }
                val (children, _) = result
                val newRoot = updateNodeInTree(root, relPath) {
                    it.copy(children = children.toMutableList(), childrenLoaded = true)
                }
                previewTree.value = newRoot
            } catch (e: Exception) {
                e.printStackTrace()
                errorMessage.emit("展开失败: ${e.message}")
            } finally {
                previewExpandLoading.value = null
            }
        }
    }

    private fun findNodeByPath(node: FileTreeItem, path: String): FileTreeItem? {
        if (node.relativePath == path) return node
        for (c in node.children) {
            val found = findNodeByPath(c, path)
            if (found != null) return found
        }
        return null
    }

    private fun updateNodeInTree(
        root: FileTreeItem,
        targetPath: String,
        transform: (FileTreeItem) -> FileTreeItem
    ): FileTreeItem {
        if (root.relativePath == targetPath) return transform(root)
        if (root.children.isEmpty()) return root
        var changed = false
        val newChildren = root.children.map { child ->
            if (targetPath == child.relativePath || targetPath.startsWith("${child.relativePath}/")) {
                val updated = updateNodeInTree(child, targetPath, transform)
                if (updated !== child) {
                    changed = true
                    updated
                } else child
            } else child
        }
        return if (changed) root.copy(children = newChildren.toMutableList()) else root
    }

    private fun doGenerateFromTreeUri(
        context: Context, uri: Uri, ignorePrompt: Boolean,
        tempSoft: Set<String>, tempHard: Set<String>,
        forceInclude: Set<String> = emptySet(),
        forceBinary: Boolean = false
    ) {
        isLoading.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                setProgress("正在准备", "正在读取项目根目录...")
                val cfg = settings.value
                val effectivePromptMode = if (ignorePrompt) "NONE" else cfg.promptMode
                val selectedPrompt = cfg.customPrompts.find { it.id == cfg.selectedCustomPromptId }
                val scanResult = SourceMergeUtils.scanDirectory(
                    context, uri, cfg.format, cfg.exportMode, effectivePromptMode,
                    cfg.softExcludeRules, cfg.hardExcludeRules, cfg.maxFileSizeKb,
                    cfg.showGlobalFileSize,
                    customPromptContent = selectedPrompt?.content ?: "",
                    customPromptTitle = selectedPrompt?.title ?: "",
                    explorePrompt = cfg.explorePrompt,
                    configPlatform = cfg.configPlatform,
                    temporarySoftExcludes = tempSoft,
                    temporaryHardExcludes = tempHard,
                    forceIncludePaths = forceInclude,
                    forceIncludeBinary = forceBinary || previewSessionForceIncludeBinary,
                    onScanProgress = { current, total, currentFile ->
                        setProgress("正在扫描文件", currentFile, current, total)
                        if (previewExportActive) previewProgress.value = current to total
                    },
                    onMergeProgress = { current, total ->
                        setProgress("正在合并文件", globalDetail.value, current, total)
                        if (previewExportActive) previewProgress.value = current to total
                    },
                    onFileStart = { currentFile ->
                        setProgress("正在合并文件", currentFile,
                            globalProgress.value.first, globalProgress.value.second)
                    }
                )
                val rootDoc = DocumentFile.fromTreeUri(context, uri)
                val folderName = rootDoc?.name ?: "Project"

                val isGodot = effectivePromptMode == "TUB_GD"
                val finalVersion = if (isGodot) scanResult.godotVersion else ""

                if (scanResult.binaryFiles.isNotEmpty()) {
                    setProgress("正在检测二进制文件", "发现 ${scanResult.binaryFiles.size} 个疑似二进制文件")
                    pendingBinaryConfirm.value = PendingBinaryConfirm(
                        sourceType = "tree",
                        folderName = folderName,
                        content = scanResult.content,
                        godotVersion = finalVersion,
                        binaryFiles = scanResult.binaryFiles,
                        sourceUri = uri,
                        promptMode = effectivePromptMode,
                        preparedRoot = scanResult.preparedRoot
                    )
                } else {
                    val saved = saveResult(context, folderName, scanResult.content, finalVersion)
                    if (saved) {
                        previewTree.value = null
                        previewProjectName.value = ""
                        previewProgress.value = 0 to 0
                        previewExportActive = false
                        pendingTempSoft = emptySet()
                        pendingTempHard = emptySet()
                        pendingForceInclude = emptySet()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                errorMessage.emit("扫描失败: ${e.message ?: "请检查是否授予了文件访问权限"}")
            } finally {
                isLoading.value = false
                previewExporting.value = false
                previewSessionForceIncludeBinary = false
                clearProgress()
            }
        }
    }

    fun addPendingMultiFile(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            var name = "unknown_file"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx != -1) name = cursor.getString(nameIdx)
                }
            }
            val ext = name.substringAfterLast(".").lowercase()
            val cfg = settings.value
            val defaultSoft = cfg.softExcludeRules.contains(".$ext")
                || cfg.softExcludeRules.contains(ext)
            val file = SelectedFile(
                uri = uri,
                name = name,
                softExcluded = defaultSoft,
                defaultSoftExcluded = defaultSoft
            )
            val list = pendingMultiFiles.value.toMutableList()
            if (list.none { it.uri == uri }) {
                list.add(file)
                pendingMultiFiles.value = list
            }
        }
    }

    fun toggleMultiFileSoftExcluded(file: SelectedFile) {
        val list = pendingMultiFiles.value.toMutableList()
        val idx = list.indexOfFirst { it.uri == file.uri }
        if (idx >= 0) {
            list[idx] = list[idx].copy(softExcluded = !list[idx].softExcluded)
            pendingMultiFiles.value = list
        }
    }

    fun removePendingMultiFile(file: SelectedFile) {
        val list = pendingMultiFiles.value.toMutableList()
        list.remove(file)
        pendingMultiFiles.value = list
    }

    fun clearPendingMultiFiles() {
        pendingMultiFiles.value = emptyList()
    }

    fun startMultiFileMerge(context: Context) {
        val files = pendingMultiFiles.value
        if (files.isEmpty()) return
        generateFromMultipleFiles(context, files)
    }

    fun generateFromMultipleFiles(context: Context, files: List<SelectedFile>) {
        isLoading.value = true
        setProgress("正在准备合并", "共 ${files.size} 个文件待合并")
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cfg = settings.value
                val scanResult = SourceMergeUtils.processMultipleFiles(
                    context, files, cfg.format, cfg.softExcludeRules, cfg.hardExcludeRules,
                    cfg.maxFileSizeKb, cfg.showGlobalFileSize,
                    onProgress = { current, total, currentFile ->
                        setProgress("正在合并文件", currentFile, current, total)
                    }
                )
                if (scanResult.binaryFiles.isNotEmpty()) {
                    setProgress("正在检测二进制文件", "发现 ${scanResult.binaryFiles.size} 个疑似二进制文件")
                    pendingBinaryConfirm.value = PendingBinaryConfirm(
                        sourceType = "multi",
                        folderName = "MultiFiles",
                        content = scanResult.content,
                        godotVersion = scanResult.godotVersion,
                        binaryFiles = scanResult.binaryFiles,
                        sourceFiles = files
                    )
                } else {
                    val saved = saveResult(context, "MultiFiles", scanResult.content, scanResult.godotVersion)
                    if (saved) clearPendingMultiFiles()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                errorMessage.emit("合并失败: ${e.message}")
            } finally {
                isLoading.value = false
                clearProgress()
            }
        }
    }

    private suspend fun saveResult(context: Context, baseName: String, text: String, godotVersion: String): Boolean {
        return try {
            setProgress("正在准备保存", "正在准备创建输出目录...")
            val cfg = settings.value
            val pathStr = if (cfg.outputPath == "APP_INTERNAL_STORAGE") {
                context.getExternalFilesDir(null)?.absolutePath ?: context.filesDir.absolutePath
            } else {
                cfg.outputPath
            }
            val outDir = File(pathStr)
            if (!outDir.exists()) {
                val created = outDir.mkdirs()
                if (!created && !outDir.exists()) {
                    throw Exception("无法创建输出目录")
                }
            }
            val ext = if (cfg.format == "MARKDOWN") "md" else cfg.format.lowercase()
            val outFile = File(outDir, "${baseName}_source.$ext")
            outFile.writeText("\uFEFF$text")

            val newResult = ExportResult(
                fileName = outFile.name, filePath = outDir.absolutePath,
                charCount = text.length, tokenCount = SourceMergeUtils.estimateTokens(text),
                lineCount = text.lines().size, fullText = text, godotVersion = godotVersion
            )
            result.value = newResult
            addHistory(newResult)
            currentScreen.value = "result"
            true
        } catch (e: SecurityException) {
            e.printStackTrace()
            showPermissionError.emit(Unit)
            false
        } catch (e: Exception) {
            e.printStackTrace()
            // 保存失败统一走「创建文件失败」弹窗（可跳转权限修复页），与旧版一致
            showPermissionError.emit(Unit)
            false
        }
    }

    private suspend fun addHistory(item: ExportResult) {
        try {
            val list = historyList.value.toMutableList()
            list.add(0, item)
            val maxHistory = settings.value.maxHistoryCount.coerceAtLeast(1)
            while (list.size > maxHistory) {
                list.removeAt(list.size - 1)
            }
            historyList.value = list
            saveHistoryToDisk(list)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun saveHistoryToDisk(list: List<ExportResult>) {
        try {
            val jsonArray = JSONArray()
            list.forEach {
                val obj = JSONObject()
                obj.put("fileName", it.fileName)
                obj.put("filePath", it.filePath)
                obj.put("charCount", it.charCount)
                obj.put("tokenCount", it.tokenCount)
                obj.put("lineCount", it.lineCount)
                obj.put("fullText", it.fullText)
                obj.put("godotVersion", it.godotVersion)
                obj.put("timestamp", it.timestamp)
                jsonArray.put(obj)
            }
            historyFile.writeText(jsonArray.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun loadHistory() {
        if (!historyFile.exists()) return
        try {
            val jsonStr = historyFile.readText().removePrefix("\uFEFF")
            if (jsonStr.isBlank()) return
            val array = JSONArray(jsonStr)
            val list = mutableListOf<ExportResult>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(ExportResult(
                    fileName = obj.getString("fileName"),
                    filePath = obj.getString("filePath"),
                    charCount = obj.getInt("charCount"),
                    tokenCount = obj.getInt("tokenCount"),
                    lineCount = obj.getInt("lineCount"),
                    fullText = obj.getString("fullText"),
                    godotVersion = obj.optString("godotVersion", "4.x"),
                    timestamp = obj.getLong("timestamp")
                ))
            }
            historyList.value = list
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun isInternalHistoryItem(item: ExportResult): Boolean {
        return item.filePath.contains("Android/data") || item.filePath == "APP_INTERNAL_STORAGE"
    }

    private fun deleteInternalHistoryFiles(items: List<ExportResult>, keep: Set<Pair<String, String>> = emptySet()): Int {
        var deleted = 0
        items.forEach { item ->
            if (!isInternalHistoryItem(item)) return@forEach
            if ((item.filePath to item.fileName) in keep) return@forEach
            try {
                val file = File(item.filePath, item.fileName)
                if (file.exists()) file.delete()
                deleted++
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return deleted
    }

    /**
     * 导入配置后，把历史记录里所有条目都在 App 的「应用内部存储」重新落一份实际文件，
     * 内容用历史记录里的完整全文，并把条目路径改成应用内部目录，之后清理历史能按正常内部文件删除并计数。
     */
    private fun materializeHistoryAsInternal(context: Context, list: List<ExportResult>): List<ExportResult> {
        if (list.isEmpty()) return list
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        if (!dir.exists()) dir.mkdirs()
        val usedNames = mutableSetOf<String>()
        return list.mapIndexed { index, item ->
            try {
                var safeName = File(item.fileName).name.ifBlank {
                    "history_${item.timestamp}_$index.md"
                }
                if (safeName in usedNames || File(dir, safeName).exists() && item.filePath != dir.absolutePath) {
                    val dot = safeName.lastIndexOf('.')
                    val base = if (dot > 0) safeName.substring(0, dot) else safeName
                    val ext = if (dot > 0) safeName.substring(dot) else ""
                    var n = 2
                    var candidate = "${base}_$n$ext"
                    while (candidate in usedNames || File(dir, candidate).exists()) {
                        n++
                        candidate = "${base}_$n$ext"
                    }
                    safeName = candidate
                }
                usedNames.add(safeName)
                val file = File(dir, safeName)
                file.writeText("\uFEFF${item.fullText}")
                item.copy(fileName = safeName, filePath = dir.absolutePath)
            } catch (e: Exception) {
                e.printStackTrace()
                item
            }
        }
    }

    fun clearHistory(onResult: (String) -> Unit) {
        val deletedInternalCount = deleteInternalHistoryFiles(historyList.value)
        historyList.value = emptyList()
        if (historyFile.exists()) historyFile.delete()

        if (deletedInternalCount > 0) {
            onResult("已清空历史，并同步清理了 $deletedInternalCount 个内部原文件")
        } else {
            onResult("历史记录已清空")
        }
    }


    private fun clearDirectoryContents(dir: File?) {
        if (dir == null || !dir.exists()) return
        dir.listFiles()?.forEach { child ->
            runCatching {
                if (child.isDirectory) child.deleteRecursively() else child.delete()
            }
        }
    }

    /**
     * 导入配置前的彻底恢复出厂：
     * 清空 SharedPreferences（设置 + 不再提醒等）、历史记录、应用内部文件、缓存（含横幅链接/图片缓存），
     * 回到首次安装的默认设置状态，并把选好的配置文件 Uri 交给引导页自动导入。
     */
    fun resetForFactoryImport(onboardingConfigUri: Uri? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            if (::appContext.isInitialized) {
                if (::prefs.isInitialized) prefs.edit().clear().commit()
                appContext.getSharedPreferences("remote_popup", Context.MODE_PRIVATE).edit().clear().commit()
                clearDirectoryContents(appContext.filesDir)
                clearDirectoryContents(appContext.cacheDir)
                clearDirectoryContents(appContext.getExternalFilesDir(null))
                clearDirectoryContents(appContext.externalCacheDir)
            }
            viewModelScope.launch(Dispatchers.Main) {
                settings.value = defaultSettings()
                // 写回默认设置，并标记内置默认规则已初始化，防止下次启动 init 时再次补齐默认规则覆盖导入结果
                updateSettings { it }
                if (::prefs.isInitialized) {
                    prefs.edit()
                        .putBoolean("defaultExcludeRulesSeeded", true)
                        .putInt("defaultExcludeRulesSeedVersion", 2)
                        .commit()
                }

                historyList.value = emptyList()
                result.value = null
                pendingMultiFiles.value = emptyList()
                pendingBinaryConfirm.value = null
                previewTree.value = null
                previewProjectName.value = ""
                previewExporting.value = false
                previewProgress.value = 0 to 0
                previewExpandLoading.value = null
                showPreviewAskDialog.value = false
                pendingTempSoft = emptySet()
                pendingTempHard = emptySet()
                pendingForceInclude = emptySet()
                previewUri = null
                previewIgnorePrompt = false
                previewSessionForceIncludeBinary = false
                previewExportActive = false
                isLoading.value = false
                clearProgress()
                isImportDeferred = false
                preImportSettings = null
                preImportHistory = null
                clearLocalStateOnOnboardingComplete = false
                currentScreen.value = "home"
                previousScreen = "home"
                pendingOnboardingConfigUri.value = onboardingConfigUri
            }
        }
    }

    fun exportConfig(context: Context, uri: Uri, onComplete: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val s = settings.value
                val sJson = JSONObject().apply {
                    put("themeMode", s.themeMode)
                    put("outputPath", s.outputPath)
                    put("format", s.format)
                    put("exportMode", s.exportMode)
                    put("promptMode", s.promptMode)
                    put("customPromptPath", s.customPromptPath)
                    put("softExcludeRules", JSONArray(s.softExcludeRules.toList()))
                    put("hardExcludeRules", JSONArray(s.hardExcludeRules.toList()))
                    put("maxFileSizeKb", s.maxFileSizeKb)
                    put("maxHistoryCount", s.maxHistoryCount)
                    put("showGlobalFileSize", s.showGlobalFileSize)
                    put("customPrompts", JSONArray().apply {
                        s.customPrompts.forEach { cp ->
                            put(JSONObject().apply {
                                put("id", cp.id)
                                put("title", cp.title)
                                put("content", cp.content)
                            })
                        }
                    })
                    put("selectedCustomPromptId", s.selectedCustomPromptId)
                    put("androidAppMode", s.androidAppMode)
                    put("preferredMode", s.preferredMode)
                    put("configPlatform", s.configPlatform)
                    put("fileTreePreviewMode", s.fileTreePreviewMode)
                put("explorePrompt", s.explorePrompt)
                }
                val historyJson = JSONArray()
                historyList.value.forEach { item ->
                    historyJson.put(JSONObject().apply {
                        put("fileName", item.fileName)
                        put("filePath", item.filePath)
                        put("charCount", item.charCount)
                        put("tokenCount", item.tokenCount)
                        put("lineCount", item.lineCount)
                        put("fullText", item.fullText)
                        put("godotVersion", item.godotVersion)
                        put("timestamp", item.timestamp)
                    })
                }
                val root = JSONObject().apply {
                    put("app", "TUB_GD")
                    put("appVersion", currentAppVersion(context))
                    // version 2：排除规则数组里包含内置默认规则（可直接还原删除状态）；version 1 为旧版（默认规则不写入数组，导入时需自动补齐）
                    put("version", 2)
                    put("exportTime", System.currentTimeMillis())
                    put("settings", sJson)
                    put("history", historyJson)
                }
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
                    out.write(bom)
                    out.write(root.toString(2).toByteArray(Charsets.UTF_8))
                } ?: throw Exception("无法写入文件")
                viewModelScope.launch(Dispatchers.Main) { onComplete("配置已导出") }
            } catch (e: Exception) {
                e.printStackTrace()
                viewModelScope.launch(Dispatchers.Main) { onComplete("导出失败: ${e.message}") }
            }
        }
    }

    fun importConfig(
        context: Context,
        uri: Uri,
        onComplete: (ImportResult) -> Unit,
        deferApply: Boolean = false
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val currentVersion = currentAppVersion(context)
            try {
                preImportSettings = settings.value
                preImportHistory = historyList.value
                isImportDeferred = deferApply

                var text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw Exception("无法读取文件")
                text = text.removePrefix("\uFEFF")

                val root = try {
                    JSONObject(text)
                } catch (e: Exception) {
                    preImportSettings = null
                    preImportHistory = null
                    viewModelScope.launch(Dispatchers.Main) {
                        onComplete(ImportResult(
                            fullySuccess = false,
                            versionMatch = false,
                            configVersion = "无法解析",
                            currentVersion = currentVersion,
                            successItems = emptyList(),
                            failedItems = listOf("配置文件无法解析，可能是版本不兼容或文件损坏")
                        ))
                    }
                    return@launch
                }

                if (root.optString("app") != "TUB_GD") {
                    preImportSettings = null
                    preImportHistory = null
                    viewModelScope.launch(Dispatchers.Main) {
                        onComplete(ImportResult(
                            fullySuccess = false,
                            versionMatch = false,
                            configVersion = root.optString("appVersion", "未知"),
                            currentVersion = currentVersion,
                            successItems = emptyList(),
                            failedItems = listOf("这不是有效的 TUB_GD 配置文件")
                        ))
                    }
                    return@launch
                }

                val configVersion = root.optString("appVersion", "未知")
                val versionMatch = configVersion != "未知" && configVersion == currentVersion

                val successItems = mutableListOf<String>()
                val failedItems = mutableListOf<String>()
                val warningItems = mutableListOf<String>()
                var settingsSuccessCount = 0
                var settingsTotalCount = 0
                var customPromptsSuccessCount = 0
                var customPromptsTotalCount = 0
                var historySuccessCount = 0
                var historyTotalCount = 0

                val knownRootKeys = setOf("app", "appVersion", "version", "exportTime", "settings", "history")
                val unknownRoot = root.keys().asSequence().filter { it !in knownRootKeys }.toList()
                if (unknownRoot.isNotEmpty()) {
                    warningItems.add("发现 ${unknownRoot.size} 个未知根属性（${unknownRoot.joinToString(", ")}），可能是新版本配置，当前版本不受影响")
                }

                val sJson = root.optJSONObject("settings")
                if (sJson != null) {
                    settingsTotalCount = 18
                    // reasoningLevel / planMode 是 v3.8.1 旧配置里的字段，当前版本已移除，识别为旧字段而不是“未知属性”
                    val deprecatedSettingsKeys = setOf("reasoningLevel", "planMode")
                    // onboardingCompleted 既不导出也不导入；旧配置里带了就静默忽略，不弹未知属性提示
                    val ignoredLegacySettingsKeys = setOf("onboardingCompleted")
                    val knownSettingsKeys = setOf(
                        "themeMode", "outputPath", "format", "exportMode", "promptMode",
                        "customPromptPath", "softExcludeRules", "hardExcludeRules",
                        "maxFileSizeKb", "maxHistoryCount", "showGlobalFileSize",
                        "customPrompts", "selectedCustomPromptId",
                        "androidAppMode", "preferredMode", "configPlatform", "fileTreePreviewMode",
                        "explorePrompt"
                    ) + deprecatedSettingsKeys
                    val deprecatedPresent = deprecatedSettingsKeys.filter { sJson.has(it) }
                    if (deprecatedPresent.isNotEmpty()) {
                        warningItems.add("已忽略旧版本字段：${deprecatedPresent.joinToString(", ")}（这些设置在当前版本已移除）")
                    }
                    val unknownSettings = sJson.keys().asSequence().filter { it !in knownSettingsKeys && it !in ignoredLegacySettingsKeys }.toList()
                    if (unknownSettings.isNotEmpty()) {
                        warningItems.add("设置中发现 ${unknownSettings.size} 个未知属性（${unknownSettings.joinToString(", ")}），可能是新版本配置，当前版本不受影响")
                    }
                    try {
                        val expectedTypes = mapOf(
                            "themeMode" to "数字",
                            "outputPath" to "字符串",
                            "format" to "字符串",
                            "exportMode" to "字符串",
                            "promptMode" to "字符串",
                            "customPromptPath" to "字符串",
                            "softExcludeRules" to "数组",
                            "hardExcludeRules" to "数组",
                            "maxFileSizeKb" to "数字",
                            "maxHistoryCount" to "数字",
                            "showGlobalFileSize" to "布尔",
                            "customPrompts" to "数组",
                            "selectedCustomPromptId" to "字符串",
                            "androidAppMode" to "布尔",
                            "preferredMode" to "字符串",
                            "configPlatform" to "字符串",
                            "fileTreePreviewMode" to "字符串",
            "explorePrompt" to "布尔"
                        )
                        val typeErrors = mutableListOf<String>()
                        for ((key, typeName) in expectedTypes) {
                            if (!sJson.has(key)) continue
                            val v = sJson.opt(key)
                            val ok = when (key) {
                                "themeMode", "maxFileSizeKb", "maxHistoryCount" -> v is Number
                                "showGlobalFileSize", "androidAppMode", "explorePrompt" -> v is Boolean
                                "softExcludeRules", "hardExcludeRules", "customPrompts" -> v is JSONArray
                                else -> v is String
                            }
                            if (ok) settingsSuccessCount++
                            else typeErrors.add("$key（期望$typeName）")
                        }
                        if (typeErrors.isNotEmpty()) {
                            failedItems.add("${typeErrors.size} 个字段类型错误：${typeErrors.joinToString(", ")}")
                        }

                        val def = defaultSettings()
                        val fallbackFields = mutableListOf<String>()

                        fun parseSetOrDefault(key: String, default: Set<String>): Set<String> {
                            if (!sJson.has(key) || sJson.isNull(key)) return default
                            val arr = sJson.optJSONArray(key)
                            if (arr == null) {
                                fallbackFields.add(key)
                                return default
                            }
                            val set = mutableSetOf<String>()
                            for (i in 0 until arr.length()) {
                                arr.optString(i, "").split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() }.forEach { set.add(it) }
                            }
                            return set
                        }

                        fun strictInt(key: String, default: Int, valid: (Int) -> Boolean): Int {
                            if (!sJson.has(key) || sJson.isNull(key)) return default
                            val v = sJson.opt(key)
                            val n = (v as? Number)?.toInt()
                            if (n != null && valid(n)) return n
                            fallbackFields.add(key)
                            return default
                        }

                        fun strictString(key: String, default: String, valid: (String) -> Boolean = { true }): String {
                            if (!sJson.has(key) || sJson.isNull(key)) return default
                            val v = sJson.opt(key)
                            if (v is String && valid(v)) return v
                            fallbackFields.add(key)
                            return default
                        }

                        fun strictBoolean(key: String, default: Boolean): Boolean {
                            if (!sJson.has(key) || sJson.isNull(key)) return default
                            val v = sJson.opt(key)
                            if (v is Boolean) return v
                            fallbackFields.add(key)
                            return default
                        }

                        val promptsArr = sJson.optJSONArray("customPrompts")
                        val hasPromptsArray = sJson.has("customPrompts") && promptsArr != null
                        customPromptsTotalCount = if (hasPromptsArray) promptsArr!!.length() else 0
                        // 导入是直接覆盖：配置里没有 customPrompts（或类型不对）就按空列表默认占位处理
                        val importedPrompts = mutableListOf<CustomPrompt>()
                        if (hasPromptsArray) {
                            val arr = promptsArr!!
                            for (pi in 0 until arr.length()) {
                                try {
                                    val po = arr.getJSONObject(pi)
                                    importedPrompts.add(CustomPrompt(
                                        id = po.optString("id", "").ifBlank { "cp_imported_$pi" },
                                        title = po.optString("title", "未命名提示词"),
                                        content = po.optString("content", "")
                                    ))
                                    customPromptsSuccessCount++
                                } catch (_: Exception) {}
                            }
                        }
                        val rawSelectedId = sJson.optString("selectedCustomPromptId", "")
                        val importedSelectedId = if (rawSelectedId.isNotBlank() && importedPrompts.any { it.id == rawSelectedId }) rawSelectedId else ""
                        if (rawSelectedId.isNotBlank() && importedSelectedId.isEmpty()) {
                            warningItems.add("配置中选中的自定义提示词不存在，已清除选中状态")
                        }

                        // 提示词模式兼容：旧版 TUB_STYLE → TUB_GD；已停用的 APP_TUB/TUB_APP/GENERAL/ADVANCED → TUB_PY
                        val rawPromptMode = strictString("promptMode", def.promptMode)
                        val mappedPromptModeBase = when (rawPromptMode) {
                            "TUB_STYLE" -> "TUB_GD"
                            "APP_TUB", "TUB_APP", "GENERAL", "ADVANCED" -> "TUB_PY"
                            else -> rawPromptMode
                        }
                        if (mappedPromptModeBase != rawPromptMode) {
                            warningItems.add("提示词模式已自动兼容：$rawPromptMode → $mappedPromptModeBase")
                        }
                        val mappedPromptMode = when {
                            mappedPromptModeBase == "CUSTOM" && importedSelectedId.isEmpty() -> {
                                warningItems.add("没有可用的自定义提示词，已自动切换为 TUB_PY")
                                "TUB_PY"
                            }
                            mappedPromptModeBase in setOf("NONE", "TUB_GD", "TUB_PY", "CUSTOM") -> mappedPromptModeBase
                            else -> {
                                if (sJson.has("promptMode")) fallbackFields.add("promptMode")
                                def.promptMode
                            }
                        }

                        // 排除规则兼容：config version < 2 的旧备份里只有用户规则，内置默认规则以前靠代码隐式生效，
                        // 导入时自动补齐内置默认软/硬排除；新备份（version 2）原样还原（包含用户删除内置规则后的状态）。
                        val configFormatVersion = root.optInt("version", 1)
                        val isLegacyRulesConfig = configFormatVersion < 2
                        val importedSoftRaw = parseSetOrDefault("softExcludeRules", def.softExcludeRules)
                        val importedHardRaw = parseSetOrDefault("hardExcludeRules", def.hardExcludeRules)
                        val appliedSoftRules = if (isLegacyRulesConfig) importedSoftRaw + def.softExcludeRules else importedSoftRaw
                        val appliedHardRules = if (isLegacyRulesConfig) importedHardRaw + def.hardExcludeRules else importedHardRaw
                        if (isLegacyRulesConfig) {
                            val addedSoft = (appliedSoftRules - importedSoftRaw).size
                            val addedHard = (appliedHardRules - importedHardRaw).size
                            warningItems.add("旧版本配置已自动补齐内置默认排除规则（软排除 $addedSoft 项、重排除 $addedHard 项）")
                        }

                        // 无效或缺失的配置项统一回退到默认配置值（首次进入 App 的配置）
                        val newSettings = def.copy(
                            themeMode = strictInt("themeMode", def.themeMode) { it in 0..2 },
                            outputPath = strictString("outputPath", def.outputPath) { it.isNotBlank() },
                            format = strictString("format", def.format) { it in setOf("TXT", "MARKDOWN", "XML") },
                            exportMode = strictString("exportMode", def.exportMode) { it in setOf("DIR_ONLY", "PROJECT_CONFIG", "FULL_EXPORT") },
                            promptMode = mappedPromptMode,
                            customPromptPath = strictString("customPromptPath", def.customPromptPath),
                            softExcludeRules = appliedSoftRules,
                            hardExcludeRules = appliedHardRules,
                            maxFileSizeKb = strictInt("maxFileSizeKb", def.maxFileSizeKb) { it > 0 },
                            maxHistoryCount = strictInt("maxHistoryCount", def.maxHistoryCount) { it > 0 },
                            showGlobalFileSize = strictBoolean("showGlobalFileSize", def.showGlobalFileSize),
                            customPrompts = importedPrompts,
                            selectedCustomPromptId = importedSelectedId,
                            androidAppMode = strictBoolean("androidAppMode", def.androidAppMode),
                            preferredMode = strictString("preferredMode", def.preferredMode) { it.isNotBlank() },
                            configPlatform = strictString("configPlatform", def.configPlatform) { it in setOf("GODOT", "APP") },
                            fileTreePreviewMode = strictString("fileTreePreviewMode", def.fileTreePreviewMode) { it in setOf("ON", "ASK", "OFF") },
                            explorePrompt = strictBoolean("explorePrompt", def.explorePrompt)
                        )
                        if (fallbackFields.isNotEmpty()) {
                            warningItems.add("以下配置项无效，已使用默认配置值：${fallbackFields.distinct().joinToString(", ")}")
                        }
                        if (deferApply) {
                            settings.value = newSettings.let { s ->
                                if (s.androidAppMode && s.hardExcludeRules.intersect(ANDROID_HARD_EXCLUDE_RULES).isEmpty()) {
                                    s.copy(androidAppMode = false)
                                } else {
                                    s
                                }
                            }
                        } else {
                            updateSettings { newSettings }
                        }
                        successItems.add("设置（已同步 $settingsSuccessCount/${expectedTypes.size} 项）")
                        if (customPromptsSuccessCount > 0) {
                            successItems.add("自定义提示词（$customPromptsSuccessCount 个）")
                        } else if (hasPromptsArray && importedPrompts.isEmpty()) {
                            successItems.add("自定义提示词（已清空）")
                        }

                        // 缺失字段：不阻塞导入，分别提示核心字段与可选字段，均已沿用当前设置
                        val coreKeyFields = listOf(
                            "themeMode", "outputPath", "format", "exportMode",
                            "promptMode", "softExcludeRules", "hardExcludeRules"
                        )
                        val missingCore = coreKeyFields.filter { !sJson.has(it) }
                        val missingOptional = knownSettingsKeys.filter {
                            it !in deprecatedSettingsKeys && !coreKeyFields.contains(it) &&
                                it != "customPrompts" && it != "selectedCustomPromptId" && !sJson.has(it)
                        }
                        val missingPromptKeys = listOf("customPrompts", "selectedCustomPromptId").filter { !sJson.has(it) }
                        if (missingCore.isNotEmpty()) {
                            warningItems.add("配置文件缺少核心设置项（${missingCore.joinToString(", ")}），已使用默认配置值")
                        }
                        if (missingOptional.isNotEmpty()) {
                            warningItems.add("配置文件缺少部分设置项（${missingOptional.joinToString(", ")}），已使用默认配置值")
                        }
                        if (missingPromptKeys.isNotEmpty()) {
                            warningItems.add("配置文件缺少 ${missingPromptKeys.joinToString(", ")}，已按空提示词默认占位处理")
                        }
                    } catch (e: Exception) {
                        failedItems.add("设置解析失败: ${e.message}")
                    }
                } else {
                    failedItems.add("配置中缺少「设置」数据")
                }

                // 导入直接覆盖：配置里没有 history 或 history 为 [] 都按清空处理
                val historyJson = root.optJSONArray("history")
                if (!root.has("history")) {
                    warningItems.add("配置未包含历史记录，已清空当前历史")
                } else if (historyJson == null) {
                    warningItems.add("配置中的历史记录格式不正确，已按空历史覆盖")
                }
                val historyArray = historyJson ?: JSONArray()
                historyTotalCount = historyArray.length()
                try {
                    val list = mutableListOf<ExportResult>()
                    var failedCount = 0
                    for (i in 0 until historyArray.length()) {
                        try {
                            val obj = historyArray.getJSONObject(i)
                            val fileName = obj.optString("fileName", "")
                            if (fileName.isBlank()) {
                                failedCount++
                            } else {
                                list.add(ExportResult(
                                    fileName = fileName,
                                    filePath = obj.optString("filePath", ""),
                                    charCount = obj.optInt("charCount", 0),
                                    tokenCount = obj.optInt("tokenCount", 0),
                                    lineCount = obj.optInt("lineCount", 0),
                                    fullText = obj.optString("fullText", ""),
                                    godotVersion = obj.optString("godotVersion", "4.x"),
                                    timestamp = obj.optLong("timestamp", 0L)
                                ))
                            }
                        } catch (e: Exception) {
                            failedCount++
                        }
                    }
                    // 导入后的历史记录全部转成应用内部文件：在应用内部目录重新创建对应文件并保存完整全文
                    val internalList = materializeHistoryAsInternal(context, list)
                    // 按配置覆盖历史：不在新历史里的旧内部原文件同步清理（延迟导入等确认后清理）
                    val newKeys = internalList.map { it.filePath to it.fileName }.toSet()
                    if (!deferApply) deleteInternalHistoryFiles(historyList.value, keep = newKeys)
                    historyList.value = internalList
                    if (!deferApply) {
                        if (internalList.isEmpty()) {
                            if (historyFile.exists()) historyFile.delete()
                        } else {
                            saveHistoryToDisk(internalList)
                        }
                    }
                    historySuccessCount = list.size
                    if (list.isEmpty()) {
                        successItems.add("历史记录（已清空）")
                    } else {
                        successItems.add("历史记录 (${list.size} 条)")
                    }
                    if (failedCount > 0) failedItems.add("${failedCount} 条历史记录解析失败（已跳过）")
                } catch (e: Exception) {
                    failedItems.add("历史记录解析失败: ${e.message}")
                }

                // 导入后清理“不再提醒”指纹和关于卡片横幅的链接/图片缓存记录
                if (deferApply) {
                    clearLocalStateOnOnboardingComplete = true
                } else {
                    RemotePopup.clearDismissed(context)
                    AboutBannerCache.clear(context)
                }

                val result = ImportResult(
                    fullySuccess = failedItems.isEmpty(),
                    versionMatch = versionMatch,
                    configVersion = configVersion,
                    currentVersion = currentVersion,
                    successItems = successItems,
                    failedItems = failedItems,
                    warningItems = warningItems,
                    successCount = settingsSuccessCount + customPromptsSuccessCount + historySuccessCount,
                    totalCount = settingsTotalCount + customPromptsTotalCount + historyTotalCount
                )
                viewModelScope.launch(Dispatchers.Main) { onComplete(result) }
            } catch (e: Exception) {
                e.printStackTrace()
                preImportSettings = null
                preImportHistory = null
                val errMsg = e.message ?: "未知错误"
                viewModelScope.launch(Dispatchers.Main) {
                    onComplete(ImportResult(
                        fullySuccess = false,
                        versionMatch = false,
                        configVersion = "未知",
                        currentVersion = currentVersion,
                        successItems = emptyList(),
                        failedItems = listOf("导入失败: $errMsg")
                    ))
                }
            }
        }
    }

    fun cancelImport() {
        val s = preImportSettings ?: return
        val h = preImportHistory ?: emptyList()
        if (isImportDeferred) {
            settings.value = s
            historyList.value = h
        } else {
            updateSettings { s }
            historyList.value = h
            saveHistoryToDisk(h)
        }
        isImportDeferred = false
        clearLocalStateOnOnboardingComplete = false
        preImportSettings = null
        preImportHistory = null
    }

    private fun currentAppVersion(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "未知"
        } catch (e: Exception) {
            "未知"
        }
    }



    private fun extractExtensionsFromBinaryFiles(files: List<String>): Set<String> {
        return files.mapNotNull { path ->
            val name = path.substringAfterLast("/")
            val dotIdx = name.lastIndexOf('.')
            if (dotIdx > 0 && dotIdx < name.length - 1) {
                name.substring(dotIdx).lowercase()
            } else null
        }.toSet()
    }

    fun confirmBinaryAddExclude(context: Context) {
        val pending = pendingBinaryConfirm.value ?: return
        val exts = extractExtensionsFromBinaryFiles(pending.binaryFiles)

        if (pending.sourceType == "preview_scan") {
            pendingBinaryConfirm.value = null
            if (exts.isNotEmpty()) {
                updateSettings { s -> s.copy(softExcludeRules = s.softExcludeRules + exts) }
            }
            val uri = pending.sourceUri ?: return
            startPreviewScan(context, uri, previewIgnorePrompt)
            return
        }

        if (exts.isEmpty()) {
            confirmBinaryContinue(context)
            return
        }
        updateSettings { s ->
            s.copy(softExcludeRules = s.softExcludeRules + exts)
        }
        pendingBinaryConfirm.value = null

        // 用已扫描结果 + 新规则直接合并，不重扫
        if (pending.sourceType == "tree" && pending.preparedRoot != null) {
            if (previewExportActive) {
                previewExporting.value = true
                previewProgress.value = 0 to 0
                viewModelScope.launch(Dispatchers.IO) {
                    try {
                        mergeFromPrepared(context, pending, forceIncludeBinary = false)
                    } catch (e: Exception) {
                        e.printStackTrace()
                        errorMessage.emit("合并失败: ${e.message}")
                    } finally {
                        previewExporting.value = false
                        previewSessionForceIncludeBinary = false
                        clearProgress()
                    }
                }
            } else {
                isLoading.value = true
                viewModelScope.launch(Dispatchers.IO) {
                    try {
                        mergeFromPrepared(context, pending, forceIncludeBinary = false)
                    } catch (e: Exception) {
                        e.printStackTrace()
                        errorMessage.emit("合并失败: ${e.message}")
                    } finally {
                        isLoading.value = false
                        clearProgress()
                    }
                }
            }
            return
        }

        // 兜底：preparedRoot 不可用，重扫（原逻辑）
        if (previewExportActive && pending.sourceType == "tree") {
            val uri = pending.sourceUri ?: return
            previewExporting.value = true
            previewProgress.value = 0 to 0
            doGenerateFromTreeUri(context, uri, previewIgnorePrompt, pendingTempSoft, pendingTempHard, pendingForceInclude)
            return
        }

        isLoading.value = true
        setProgress("正在重新扫描", "正在应用新的排除规则后重新扫描...")
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cfg = settings.value
                val selectedPrompt = cfg.customPrompts.find { it.id == cfg.selectedCustomPromptId }
                val scanResult = when (pending.sourceType) {
                    "tree" -> {
                        val uri = pending.sourceUri ?: return@launch
                        SourceMergeUtils.scanDirectory(
                            context, uri, cfg.format, cfg.exportMode, pending.promptMode,
                            cfg.softExcludeRules, cfg.hardExcludeRules, cfg.maxFileSizeKb,
                            cfg.showGlobalFileSize,
                            customPromptContent = selectedPrompt?.content ?: "",
                            customPromptTitle = selectedPrompt?.title ?: "",
                            explorePrompt = cfg.explorePrompt,
                            configPlatform = cfg.configPlatform
                        )
                    }
                    else -> {
                        val files = pending.sourceFiles ?: return@launch
                        SourceMergeUtils.processMultipleFiles(
                            context, files, cfg.format, cfg.softExcludeRules, cfg.hardExcludeRules,
                            cfg.maxFileSizeKb, cfg.showGlobalFileSize
                        )
                    }
                }
                if (scanResult.binaryFiles.isNotEmpty()) {
                    pendingBinaryConfirm.value = PendingBinaryConfirm(
                        sourceType = pending.sourceType,
                        folderName = pending.folderName,
                        content = scanResult.content,
                        godotVersion = scanResult.godotVersion,
                        binaryFiles = scanResult.binaryFiles,
                        sourceUri = pending.sourceUri,
                        sourceFiles = pending.sourceFiles,
                        promptMode = pending.promptMode
                    )
                } else {
                    val saved = saveResult(context, pending.folderName, scanResult.content, scanResult.godotVersion)
                    if (saved && pending.sourceType == "multi") {
                        clearPendingMultiFiles()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                showPermissionError.emit(Unit)
            } finally {
                isLoading.value = false
                clearProgress()
            }
        }
    }

    fun confirmBinaryContinue(context: Context) {
        val pending = pendingBinaryConfirm.value ?: return

        if (pending.sourceType == "preview_scan") {
            pendingBinaryConfirm.value = null
            val uri = pending.sourceUri ?: return
            previewSessionForceIncludeBinary = true
            isLoading.value = true
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val cfg = settings.value
                    val result = SourceMergeUtils.scanStructureLazy(
                        context, uri, cfg.softExcludeRules, cfg.hardExcludeRules, detectBinary = false
                    )
                    if (result == null) {
                        errorMessage.emit("无法读取该文件夹")
                        return@launch
                    }
                    previewTree.value = result.tree
                    previewProjectName.value = result.tree.name
                    previewExporting.value = false
                    currentScreen.value = "file_tree_preview"
                } catch (e: Exception) {
                    e.printStackTrace()
                    errorMessage.emit("读取结构失败: ${e.message}")
                    // 异常时清掉，避免下次非预览导出继承本次强制提取状态
                    previewSessionForceIncludeBinary = false
                } finally {
                    isLoading.value = false
                }
            }
            return
        }

        pendingBinaryConfirm.value = null

        // 用已扫描结果直接合并，不重扫
        if (pending.sourceType == "tree" && pending.preparedRoot != null) {
            if (previewExportActive) {
                previewExporting.value = true
                previewProgress.value = 0 to 0
                viewModelScope.launch(Dispatchers.IO) {
                    try {
                        mergeFromPrepared(context, pending, forceIncludeBinary = true)
                    } catch (e: Exception) {
                        e.printStackTrace()
                        errorMessage.emit("合并失败: ${e.message}")
                    } finally {
                        previewExporting.value = false
                        previewSessionForceIncludeBinary = false
                        clearProgress()
                    }
                }
            } else {
                isLoading.value = true
                viewModelScope.launch(Dispatchers.IO) {
                    try {
                        mergeFromPrepared(context, pending, forceIncludeBinary = true)
                    } catch (e: Exception) {
                        e.printStackTrace()
                        errorMessage.emit("合并失败: ${e.message}")
                    } finally {
                        isLoading.value = false
                        clearProgress()
                    }
                }
            }
            return
        }

        // 兜底：preparedRoot 不可用，重扫（原逻辑）
        if (previewExportActive && pending.sourceType == "tree") {
            val uri = pending.sourceUri ?: return
            previewExporting.value = true
            previewProgress.value = 0 to 0
            doGenerateFromTreeUri(context, uri, previewIgnorePrompt, pendingTempSoft, pendingTempHard, pendingForceInclude, forceBinary = true)
            return
        }

        isLoading.value = true
        setProgress("正在重新扫描", "正在包含所有文件重新扫描...")
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cfg = settings.value
                val selectedPrompt = cfg.customPrompts.find { it.id == cfg.selectedCustomPromptId }
                val scanResult = when (pending.sourceType) {
                    "tree" -> {
                        val uri = pending.sourceUri ?: return@launch
                        SourceMergeUtils.scanDirectory(
                            context, uri, cfg.format, cfg.exportMode, pending.promptMode,
                            cfg.softExcludeRules, cfg.hardExcludeRules, cfg.maxFileSizeKb,
                            cfg.showGlobalFileSize,
                            customPromptContent = selectedPrompt?.content ?: "",
                            customPromptTitle = selectedPrompt?.title ?: "",
                            explorePrompt = cfg.explorePrompt,
                            forceIncludeBinary = true
                        )
                    }
                    else -> {
                        val files = pending.sourceFiles ?: return@launch
                        SourceMergeUtils.processMultipleFiles(
                            context, files, cfg.format, cfg.softExcludeRules, cfg.hardExcludeRules,
                            cfg.maxFileSizeKb, cfg.showGlobalFileSize, forceIncludeBinary = true
                        )
                    }
                }
                val saved = saveResult(context, pending.folderName, scanResult.content, scanResult.godotVersion)
                if (saved && pending.sourceType == "multi") {
                    clearPendingMultiFiles()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                showPermissionError.emit(Unit)
            } finally {
                isLoading.value = false
                clearProgress()
            }
        }
    }

    fun cancelBinaryConfirm() {
        val pending = pendingBinaryConfirm.value
        pendingBinaryConfirm.value = null
        if (pending?.sourceType == "preview_scan") {
            previewUri = null
            previewIgnorePrompt = false
            previewSessionForceIncludeBinary = false
        }
    }

    fun viewHistoryItem(item: ExportResult) {
        result.value = item
        currentScreen.value = "result"
    }

    fun completeOnboarding(path: String, preferredMode: String, keepImportedPromptMode: Boolean = false) {
        updateSettings { s ->
            val base = s.copy(
                outputPath = path,
                preferredMode = preferredMode,
                onboardingCompleted = true
            )
            if (keepImportedPromptMode) {
                base
            } else if (s.promptMode == "CUSTOM" && s.customPrompts.isNotEmpty()) {
                base
            } else {
                base.copy(
                    promptMode = "TUB_PY",
                    format = "MARKDOWN",
                    exportMode = "FULL_EXPORT"
                )
            }
        }
        if (historyList.value.isEmpty()) {
            if (historyFile.exists()) historyFile.delete()
        } else {
            saveHistoryToDisk(historyList.value)
        }
        if (isImportDeferred) {
            val oldHistory = preImportHistory
            if (oldHistory != null) {
                val newKeys = historyList.value.map { it.filePath to it.fileName }.toSet()
                deleteInternalHistoryFiles(oldHistory, keep = newKeys)
                if (historyList.value.isEmpty() && historyFile.exists()) historyFile.delete()
            }
        }
        if (clearLocalStateOnOnboardingComplete) {
            if (::appContext.isInitialized) {
                RemotePopup.clearDismissed(appContext)
                AboutBannerCache.clear(appContext)
            }
            clearLocalStateOnOnboardingComplete = false
        }
        isImportDeferred = false
        preImportSettings = null
        preImportHistory = null
    }

    private fun serializeCustomPrompts(prompts: List<CustomPrompt>): String {
        val arr = JSONArray()
        prompts.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("title", it.title)
                put("content", it.content)
            })
        }
        return arr.toString()
    }

    private fun deserializeCustomPrompts(json: String): List<CustomPrompt> {
        if (json.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val list = mutableListOf<CustomPrompt>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(CustomPrompt(
                    id = o.optString("id", ""),
                    title = o.optString("title", ""),
                    content = o.optString("content", "")
                ))
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun addCustomPrompt(title: String, content: String) {
        val id = "cp_" + System.currentTimeMillis() + "_" + (100..999).random()
        updateSettings {
            val usedTitles = it.customPrompts.map { p -> p.title }.toSet()
            val finalTitle = if (title.isBlank()) {
                var n = 1
                var t = "未命名"
                while (t in usedTitles) { n++; t = "未命名 ($n)" }
                t
            } else title
            it.copy(
                customPrompts = it.customPrompts + CustomPrompt(
                    id = id,
                    title = finalTitle,
                    content = content
                ),
                selectedCustomPromptId = id,
                promptMode = "CUSTOM"
            )
        }
    }

    fun removeCustomPrompt(id: String) {
        updateSettings {
            val newList = it.customPrompts.filter { p -> p.id != id }
            val wasSelected = it.selectedCustomPromptId == id
            it.copy(
                customPrompts = newList,
                selectedCustomPromptId = if (wasSelected) "" else it.selectedCustomPromptId,
                promptMode = if (wasSelected && it.promptMode == "CUSTOM") "TUB_PY" else it.promptMode
            )
        }
    }

    fun selectCustomPrompt(id: String) {
        updateSettings { it.copy(selectedCustomPromptId = id, promptMode = "CUSTOM") }
    }

    fun updateCustomPrompt(id: String, title: String, content: String) {
        updateSettings {
            val newList = it.customPrompts.map { p ->
                if (p.id == id) p.copy(
                    title = title.ifBlank { "未命名提示词" },
                    content = content
                ) else p
            }
            it.copy(customPrompts = newList)
        }
    }
}
