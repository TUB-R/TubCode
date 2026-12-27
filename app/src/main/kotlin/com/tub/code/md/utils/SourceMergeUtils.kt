package com.tub.code.md.utils

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.tub.code.md.SelectedFile
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

object SourceMergeUtils {
    val DEFAULT_HARD_DIRS = setOf(".git", ".svn", ".idea", ".vscode", ".vs", ".gradle", "node_modules", "__pycache__", "build", "dist", ".godot", ".import")
    val DEFAULT_SOFT_EXTS = setOf(
        ".png", ".jpg", ".jpeg", ".gif", ".webp", ".ico", ".psd", ".tga", ".exr", ".hdr", ".dds", ".ktx", ".basis", 
        ".glb", ".fbx", ".blend", 
        ".mp3", ".wav", ".ogg", ".mp4", ".ogv", 
        ".zip", ".tar", ".gz", ".rar", ".7z", ".apk", ".exe", ".dll",
        ".res", ".scn", ".mesh", ".anim", ".material", ".font", ".fontdata", ".theme", ".translation",
        ".ttf", ".otf", ".woff", ".woff2",
        ".bin", ".dat", ".pck", ".pak",
        ".so", ".dylib", ".a", ".lib", ".o"
    )

    // 用户停用的内置默认规则（设置页删掉内置规则即停用；手动/二进制自动重新添加同名规则即恢复启用）
    @Volatile
    var disabledDefaultSoft: Set<String> = emptySet()
    @Volatile
    var disabledDefaultHard: Set<String> = emptySet()

    /** 当前生效的内置默认软排除（默认集合 - 已停用） */
    fun activeDefaultSoft(): Set<String> = DEFAULT_SOFT_EXTS - disabledDefaultSoft

    /** 当前生效的内置默认重排除（默认集合 - 已停用） */
    fun activeDefaultHard(): Set<String> = activeDefaultHard() - disabledDefaultHard

    // 已知纯文本扩展名：扫描时跳过二进制检测，直接视为文本
    // 注意：这里是"跳过检测"不是"强制包含"，软排除规则优先级更高
    val KNOWN_TEXT_EXTS = setOf(
        "txt", "md", "markdown", "json", "xml", "yaml", "yml", "toml", "ini", "cfg", "conf",
        "properties", "env", "log", "csv", "tsv",
        "kt", "kts", "java", "py", "gd", "c", "cpp", "cc", "cxx", "h", "hpp",
        "cs", "js", "mjs", "ts", "tsx", "jsx", "go", "rs", "swift", "php", "rb", "lua",
        "dart", "r", "sh", "bash", "zsh", "bat", "cmd", "ps1",
        "html", "htm", "css", "scss", "less", "svg", "sql", "gradle",
        "glsl", "frag", "vert", "gdshader", "shader", "hlsl",
        "obj", "mtl", "tscn", "tres", "godot", "import", "uid",
        "license", "gitignore", "gitattributes", "editorconfig"
    )

    data class FileNode(
        val name: String, val isDir: Boolean, val uri: Uri, val size: Long, 
        val documentFile: DocumentFile? = null, val children: MutableList<FileNode> = mutableListOf()
    )

    data class ScanResult(
        val content: String,
        val godotVersion: String,
        val binaryFiles: List<String> = emptyList(),
        val preparedRoot: FileNode? = null
    )

    data class ScanStructureResult(
        val tree: com.tub.code.md.FileTreeItem,
        val binaryFiles: List<String> = emptyList()
    )

    fun formatSize(size: Long): String {
        return if (size < 1024) "$size B"
        else if (size < 1024 * 1024) String.format(Locale.US, "%.1f KB", size / 1024.0)
        else String.format(Locale.US, "%.1f MB", size / (1024.0 * 1024.0))
    }

    /**
     * 中文感知的 Token 估算。
     * CJK 字符（汉字 / 日文假名 / 韩文 / 全角标点）约 1.5 token/字，
     * 其他字符（ASCII 等）约 0.25 token/字（即 4 字符 ≈ 1 token）。
     * 相比旧版 text.length / 4，中文项目不会再严重低估。
     */
    fun estimateTokens(text: String): Int {
        if (text.isEmpty()) return 0
        var cjkCount = 0
        var otherCount = 0
        for (c in text) {
            if (c in '\u4E00'..'\u9FFF' ||
                c in '\u3040'..'\u30FF' ||
                c in '\uAC00'..'\uD7AF' ||
                c in '\uFF00'..'\uFFEF'
            ) {
                cjkCount++
            } else {
                otherCount++
            }
        }
        return (cjkCount * 1.5 + otherCount / 4.0).toInt()
    }

    fun scanDirectory(
        context: Context, treeUri: Uri, outputFormat: String, exportMode: String, promptMode: String,
        softExcludes: Set<String>, hardExcludes: Set<String>, maxFileSizeKb: Int, showGlobalFileSize: Boolean,
        customPromptContent: String = "", customPromptTitle: String = "",
        forceIncludeBinary: Boolean = false, configPlatform: String = "GODOT",
        explorePrompt: Boolean = true,
        onProgress: ((Int) -> Unit)? = null,
        temporarySoftExcludes: Set<String> = emptySet(),
        temporaryHardExcludes: Set<String> = emptySet(),
        onMergeProgress: ((current: Int, total: Int) -> Unit)? = null,
        onScanProgress: ((current: Int, total: Int, currentFile: String) -> Unit)? = null,
        onFileStart: ((currentFile: String) -> Unit)? = null,
        forceIncludePaths: Set<String> = emptySet()
    ): ScanResult {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri) ?: return ScanResult("无法读取该文件夹", "Unknown")
        
        var detectedVersion = "Unknown"
        val projectFile = rootDoc.findFile("project.godot")
        if (projectFile != null && projectFile.isFile) {
            try {
                val text = context.contentResolver.openInputStream(projectFile.uri)?.bufferedReader()?.use { it.readText() } ?: ""
                    val regexFeatures = Regex("""config/features\s*=\s*PackedStringArray\(\s*"([^"]+)"""")
                val match = regexFeatures.find(text)
                if (match != null) {
                    val rawVer = match.groupValues[1]
                    val parts = rawVer.split(".")
                    if (parts.size >= 2) {
                        detectedVersion = "${parts[0]}.${parts[1]}"
                    } else {
                        detectedVersion = rawVer
                    }
                } else if (text.contains("config_version=5")) {
                    detectedVersion = "4.x"
                }
            } catch (e: Exception) {}
        }

        val rootNode = FileNode(rootDoc.name ?: "Project", true, rootDoc.uri, 0, rootDoc)
        val tmpHardSet = temporaryHardExcludes.toSet()

        val mergedSoftExcludes = softExcludes + activeDefaultSoft() + temporarySoftExcludes
        val binaryFiles = mutableListOf<String>()

        val totalFilesForProgress = fastCountFiles(rootDoc, hardExcludes, tmpHardSet)
        onScanProgress?.invoke(0, totalFilesForProgress, "")
        onProgress?.invoke(0)

        var scannedCount = 0
        fun parseDir(doc: DocumentFile, node: FileNode, parentPath: String) {
            doc.listFiles().forEach { child ->
                val childName = child.name ?: ""
                val relPath = if (parentPath.isEmpty()) childName else "$parentPath/$childName"
                if (child.isDirectory) {
                    val isHardDir = activeDefaultHard().contains(childName)
                        || hardExcludes.contains(childName)
                        || hardExcludes.contains("$childName/")
                        || tmpHardSet.contains(relPath)
                    if (!isHardDir) {
                        val childNode = FileNode(childName, true, child.uri, 0, child)
                        node.children.add(childNode)
                        parseDir(child, childNode, relPath)
                    }
                } else {
                    val ext = childName.substringAfterLast(".").lowercase()
                    val isHardFile = hardExcludes.contains(".$ext")
                        || hardExcludes.contains(ext)
                        || tmpHardSet.contains(relPath)
                    if (!isHardFile) {
                        node.children.add(FileNode(childName, false, child.uri, child.length(), child))
                        scannedCount++
                        onProgress?.invoke(scannedCount)
                        onScanProgress?.invoke(scannedCount, totalFilesForProgress, relPath)

                        val isForceInc = isForceIncluded(relPath, forceIncludePaths)
                        val isSoftFiltered = !isForceInc && (
                            mergedSoftExcludes.contains(".$ext")
                                || mergedSoftExcludes.contains(ext)
                                || isTempSoftMatch(relPath, mergedSoftExcludes)
                        )
                        val isOversize = child.length() > maxFileSizeKb * 1024L
                        val isKnownText = KNOWN_TEXT_EXTS.contains(ext)
                        if (exportMode == "FULL_EXPORT" && !isForceInc && !isSoftFiltered && !isOversize &&
                            !forceIncludeBinary && !isKnownText &&
                            isBinaryQuickCheck(context, child.uri, child.length())
                        ) {
                            binaryFiles.add(relPath)
                        }
                    }
                }
            }
        }
        parseDir(rootDoc, rootNode, "")
        onProgress?.invoke(scannedCount)
        onScanProgress?.invoke(scannedCount, totalFilesForProgress, "")

        if (binaryFiles.isNotEmpty() && !forceIncludeBinary) {
            return ScanResult("", detectedVersion, binaryFiles, rootNode)
        }
        val content = buildOutput(context, rootNode.name, rootNode, outputFormat, exportMode, promptMode, mergedSoftExcludes, maxFileSizeKb, showGlobalFileSize, detectedVersion, customPromptContent, customPromptTitle, binaryFiles, forceIncludeBinary, configPlatform, explorePrompt = explorePrompt, onMergeProgress = onMergeProgress, onFileStart = onFileStart, forceIncludePaths = forceIncludePaths)
        return ScanResult(content, detectedVersion, binaryFiles)
    }

    fun scanStructure(
        context: Context, treeUri: Uri,
        softExcludes: Set<String>, hardExcludes: Set<String>,
        detectBinary: Boolean = true
    ): ScanStructureResult? {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        val mergedSoft = softExcludes + activeDefaultSoft()
        val binaryFiles = mutableListOf<String>()
        val root = com.tub.code.md.FileTreeItem(
            name = rootDoc.name ?: "Project",
            relativePath = "",
            isDir = true,
            size = 0
        )
        fun walk(doc: DocumentFile, parent: com.tub.code.md.FileTreeItem, parentPath: String) {
            doc.listFiles().forEach { child ->
                val childName = child.name ?: ""
                val relPath = if (parentPath.isEmpty()) childName else "$parentPath/$childName"
                if (child.isDirectory) {
                    val isHardDir = activeDefaultHard().contains(childName)
                        || hardExcludes.contains(childName)
                        || hardExcludes.contains("$childName/")
                    if (!isHardDir) {
                        val node = com.tub.code.md.FileTreeItem(
                            name = childName,
                            relativePath = relPath,
                            isDir = true,
                            size = 0,
                            uri = child.uri,
                            childrenLoaded = true
                        )
                        parent.children.add(node)
                        walk(child, node, relPath)
                    }
                } else {
                    val ext = childName.substringAfterLast(".").lowercase()
                    val isHardFile = hardExcludes.contains(".$ext") || hardExcludes.contains(ext)
                    if (!isHardFile) {
                        parent.children.add(
                            com.tub.code.md.FileTreeItem(
                                name = childName,
                                relativePath = relPath,
                                isDir = false,
                                size = child.length(),
                                uri = child.uri,
                                childrenLoaded = true
                            )
                        )
                        if (detectBinary) {
                            val isSoftFiltered = mergedSoft.contains(".$ext") || mergedSoft.contains(ext)
                            val isKnownText = KNOWN_TEXT_EXTS.contains(ext)
                            if (!isSoftFiltered && !isKnownText &&
                                isBinaryQuickCheck(context, child.uri, child.length())
                            ) {
                                binaryFiles.add(relPath)
                            }
                        }
                    }
                }
            }
        }
        walk(rootDoc, root, "")
        return ScanStructureResult(root, binaryFiles)
    }

    fun scanStructureLazy(
        context: Context, treeUri: Uri,
        softExcludes: Set<String>, hardExcludes: Set<String>,
        detectBinary: Boolean = true
    ): ScanStructureResult? {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        val mergedSoft = softExcludes + activeDefaultSoft()
        val binaryFiles = mutableListOf<String>()
        val root = com.tub.code.md.FileTreeItem(
            name = rootDoc.name ?: "Project",
            relativePath = "",
            isDir = true,
            size = 0,
            uri = rootDoc.uri,
            childrenLoaded = true
        )

        rootDoc.listFiles().forEach { child ->
            val childName = child.name ?: ""
            val relPath = childName
            if (child.isDirectory) {
                val isHardDir = activeDefaultHard().contains(childName)
                    || hardExcludes.contains(childName)
                    || hardExcludes.contains("$childName/")
                if (!isHardDir) {
                    root.children.add(com.tub.code.md.FileTreeItem(
                        name = childName,
                        relativePath = relPath,
                        isDir = true,
                        size = 0,
                        uri = child.uri,
                        childrenLoaded = false
                    ))
                }
            } else {
                val ext = childName.substringAfterLast(".").lowercase()
                val isHardFile = hardExcludes.contains(".$ext") || hardExcludes.contains(ext)
                if (!isHardFile) {
                    root.children.add(com.tub.code.md.FileTreeItem(
                        name = childName,
                        relativePath = relPath,
                        isDir = false,
                        size = child.length(),
                        uri = child.uri,
                        childrenLoaded = true
                    ))
                    if (detectBinary) {
                        val isSoftFiltered = mergedSoft.contains(".$ext") || mergedSoft.contains(ext)
                        val isKnownText = KNOWN_TEXT_EXTS.contains(ext)
                        if (!isSoftFiltered && !isKnownText &&
                            isBinaryQuickCheck(context, child.uri, child.length())
                        ) {
                            binaryFiles.add(relPath)
                        }
                    }
                }
            }
        }
        return ScanStructureResult(root, binaryFiles)
    }

    fun mergePreparedScan(
        context: Context, preparedRoot: FileNode,
        outputFormat: String, exportMode: String, promptMode: String,
        softExcludes: Set<String>, hardExcludes: Set<String>, maxFileSizeKb: Int, showGlobalFileSize: Boolean,
        customPromptContent: String = "", customPromptTitle: String = "",
        forceIncludeBinary: Boolean = true, configPlatform: String = "GODOT",
        explorePrompt: Boolean = true,
        temporarySoftExcludes: Set<String> = emptySet(),
        temporaryHardExcludes: Set<String> = emptySet(),
        onMergeProgress: ((current: Int, total: Int) -> Unit)? = null,
        onFileStart: ((currentFile: String) -> Unit)? = null,
        forceIncludePaths: Set<String> = emptySet()
    ): ScanResult {
        val mergedSoft = softExcludes + activeDefaultSoft() + temporarySoftExcludes
        val binaryFiles = mutableListOf<String>()
        val version = detectGodotVersion(context, preparedRoot)
        val content = buildOutput(
            context, preparedRoot.name, preparedRoot, outputFormat, exportMode, promptMode,
            mergedSoft, maxFileSizeKb, showGlobalFileSize, version,
            customPromptContent, customPromptTitle, binaryFiles,
            forceIncludeBinary, configPlatform,
            explorePrompt = explorePrompt,
            onMergeProgress = onMergeProgress,
            onFileStart = onFileStart,
            forceIncludePaths = forceIncludePaths
        )
        return ScanResult(content, version, binaryFiles)
    }

    private fun detectGodotVersion(context: Context, rootNode: FileNode): String {
        val projectFile = rootNode.children.find { it.name == "project.godot" && !it.isDir } ?: return "Unknown"
        return try {
            val text = context.contentResolver.openInputStream(projectFile.uri)?.bufferedReader()?.use { it.readText() } ?: return "Unknown"
            val regexFeatures = Regex("""config/features\s*=\s*PackedStringArray\(\s*"([^"]+)"""")
            val match = regexFeatures.find(text)
            if (match != null) {
                val rawVer = match.groupValues[1]
                val parts = rawVer.split(".")
                if (parts.size >= 2) "${parts[0]}.${parts[1]}" else rawVer
            } else if (text.contains("config_version=5")) "4.x" else "Unknown"
        } catch (e: Exception) { "Unknown" }
    }

    fun scanChildrenOf(
        context: Context, treeUri: Uri, parentRelPath: String,
        softExcludes: Set<String>, hardExcludes: Set<String>,
        detectBinary: Boolean = true
    ): Pair<List<com.tub.code.md.FileTreeItem>, List<String>>? {
        var current = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        if (parentRelPath.isNotEmpty()) {
            for (seg in parentRelPath.split("/")) {
                if (seg.isEmpty()) continue
                current = current.findFile(seg) ?: return null
            }
        }
        if (!current.isDirectory) return null

        val mergedSoft = softExcludes + activeDefaultSoft()
        val children = mutableListOf<com.tub.code.md.FileTreeItem>()
        val binaryFiles = mutableListOf<String>()

        current.listFiles().forEach { child ->
            val childName = child.name ?: ""
            val relPath = if (parentRelPath.isEmpty()) childName else "$parentRelPath/$childName"
            if (child.isDirectory) {
                val isHardDir = activeDefaultHard().contains(childName)
                    || hardExcludes.contains(childName)
                    || hardExcludes.contains("$childName/")
                if (!isHardDir) {
                    children.add(com.tub.code.md.FileTreeItem(
                        name = childName,
                        relativePath = relPath,
                        isDir = true,
                        size = 0,
                        uri = child.uri,
                        childrenLoaded = false
                    ))
                }
            } else {
                val ext = childName.substringAfterLast(".").lowercase()
                val isHardFile = hardExcludes.contains(".$ext") || hardExcludes.contains(ext)
                if (!isHardFile) {
                    children.add(com.tub.code.md.FileTreeItem(
                        name = childName,
                        relativePath = relPath,
                        isDir = false,
                        size = child.length(),
                        uri = child.uri,
                        childrenLoaded = true
                    ))
                    if (detectBinary) {
                        val isSoftFiltered = mergedSoft.contains(".$ext") || mergedSoft.contains(ext)
                        val isKnownText = KNOWN_TEXT_EXTS.contains(ext)
                        if (!isSoftFiltered && !isKnownText &&
                            isBinaryQuickCheck(context, child.uri, child.length())
                        ) {
                            binaryFiles.add(relPath)
                        }
                    }
                }
            }
        }
        return children to binaryFiles
    }

    private fun isBinaryQuickCheck(context: Context, uri: Uri, size: Long): Boolean {
        if (size == 0L) return false
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(1024)
                val read = input.read(buffer)
                if (read <= 0) return@use false
                val isBom = (read >= 3 &&
                    buffer[0] == 0xEF.toByte() && buffer[1] == 0xBB.toByte() && buffer[2] == 0xBF.toByte()) ||
                    (read >= 2 && (
                        (buffer[0] == 0xFF.toByte() && buffer[1] == 0xFE.toByte()) ||
                        (buffer[0] == 0xFE.toByte() && buffer[1] == 0xFF.toByte())
                    ))
                if (isBom) return@use false
                for (i in 0 until read) {
                    if (buffer[i] == 0.toByte()) return@use true
                }
                false
            } ?: false
        } catch (_: Exception) { false }
    }

    private fun fastCountFiles(
        rootDoc: DocumentFile,
        hardExcludes: Set<String>,
        tmpHardSet: Set<String>
    ): Int {
        var count = 0
        fun walk(doc: DocumentFile, parentPath: String) {
            doc.listFiles().forEach { child ->
                val childName = child.name ?: ""
                val relPath = if (parentPath.isEmpty()) childName else "$parentPath/$childName"
                if (child.isDirectory) {
                    val isHardDir = activeDefaultHard().contains(childName)
                        || hardExcludes.contains(childName)
                        || hardExcludes.contains("$childName/")
                        || tmpHardSet.contains(relPath)
                    if (!isHardDir) walk(child, relPath)
                } else {
                    val ext = childName.substringAfterLast(".").lowercase()
                    val isHardFile = hardExcludes.contains(".$ext")
                        || hardExcludes.contains(ext)
                        || tmpHardSet.contains(relPath)
                    if (!isHardFile) count++
                }
            }
        }
        walk(rootDoc, "")
        return count
    }

    fun processMultipleFiles(
        context: Context, files: List<SelectedFile>, outputFormat: String, 
        softExcludes: Set<String>, hardExcludes: Set<String>, maxFileSizeKb: Int, showGlobalFileSize: Boolean,
        forceIncludeBinary: Boolean = false,
        onProgress: ((current: Int, total: Int, currentFile: String) -> Unit)? = null
    ): ScanResult {
        val sb = StringBuilder()
        val binaryFiles = mutableListOf<String>()
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val detectedVersion = ""
        val totalFiles = files.size
        onProgress?.invoke(0, totalFiles, "")

        if (outputFormat == "XML") {
            sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<project name=\"MultiFiles\" generated=\"$date\">\n")
            sb.append("  <files>\n")
            files.forEachIndexed { fileIndex, file ->
                val uri = file.uri
                val name = file.name
                val pathStr = getDisplayNameAndPath(context, uri).second
                var size = 0L
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx != -1) size = cursor.getLong(sizeIdx)
                    }
                }
                
                val ext = name.substringAfterLast(".").lowercase()
                val isHardFiltered = hardExcludes.contains(".$ext") || hardExcludes.contains(ext)
                val isSoftFiltered = file.softExcluded
                val isUserForceInclude = file.defaultSoftExcluded && !file.softExcluded
                
                if (!isHardFiltered) {
                    val sizeAttr = if (showGlobalFileSize) " size=\"${formatSize(size)}\"" else ""
                    val lang = getLang(ext)
                    val langAttr = if (lang.isNotEmpty()) " language=\"$lang\"" else ""
                    sb.append("    <file path=\"$pathStr\"$langAttr$sizeAttr>\n")
                    
                    if (isSoftFiltered) {
                        sb.append("      <![CDATA[\n[内容已省略：命中软排除规则]\n]]>\n")
                    } else {
                        val forceExtract = isUserForceInclude || forceIncludeBinary
                        val rawText = if (forceExtract) readTextForceInclude(context, uri, size)
                                      else readTextIfNotBinary(context, uri, size)
                        when {
                            rawText != null -> {
                                val text = rawText.replace("]]>", "]]]]><![CDATA[>")
                                sb.append("      <![CDATA[\n$text\n]]>\n")
                            }
                            else -> {
                                binaryFiles.add(pathStr)
                                sb.append("      <![CDATA[\n[二进制资源已省略]\n]]>\n")
                            }
                        }
                    }
                    sb.append("    </file>\n")
                }
                onProgress?.invoke(fileIndex + 1, totalFiles, name)
            }
            sb.append("  </files>\n</project>")
            return ScanResult(sb.toString(), detectedVersion, binaryFiles)
        }

        val isMd = (outputFormat == "MARKDOWN")
        if (isMd) sb.append("# 多文件合并\n\n> 文件数: ${files.size} | 生成时间: $date\n\n")
        else sb.append("多文件合并\n文件数: ${files.size} | 生成时间: $date\n\n")
        
        files.forEachIndexed { index, file ->
            val uri = file.uri
            val name = file.name
            val pathStr = getDisplayNameAndPath(context, uri).second
            var size = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx != -1) size = cursor.getLong(sizeIdx)
                }
            }
            
            val ext = name.substringAfterLast(".").lowercase()
            val isHardFiltered = hardExcludes.contains(".$ext") || hardExcludes.contains(ext)
            val isSoftFiltered = file.softExcluded
            val isUserForceInclude = file.defaultSoftExcluded && !file.softExcluded
            
            if (!isHardFiltered) {
                val sizeStr = if (showGlobalFileSize) " (${formatSize(size)})" else ""
                if (isMd) sb.append("\n---\n### [${index + 1}/${files.size}] $pathStr$sizeStr\n\n") 
                else sb.append("\n==================================================\n[${index + 1}/${files.size}] $pathStr$sizeStr\n==================================================\n\n")
                
                if (isSoftFiltered) {
                    sb.append("> **[内容已省略]** 命中软排除规则过滤。\n\n")
                } else {
                    val forceExtract = isUserForceInclude || forceIncludeBinary
                    val text = if (forceExtract) readTextForceInclude(context, uri, size)
                               else readTextIfNotBinary(context, uri, size)
                    when {
                        text != null -> {
                            if (isMd) sb.append("```${getLang(ext)}\n").append(text).append("\n```\n\n")
                            else sb.append(text).append("\n\n")
                        }
                        else -> {
                            binaryFiles.add(pathStr)
                            sb.append("> **[内容已省略]** 二进制资源，文件大小: ${formatSize(size)}\n\n")
                        }
                    }
                }
            }
            onProgress?.invoke(index + 1, totalFiles, name)
        }
        return ScanResult(sb.toString(), detectedVersion, binaryFiles)
    }

    private fun getDisplayNameAndPath(context: Context, uri: Uri): Pair<String, String> {
        var name = "unknown_file"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx != -1) name = cursor.getString(nameIdx)
            }
        }

        var path = uri.path ?: return Pair(name, name)

        // 部分 SAF URI 的 path 未解码，含 %3A (%:) / %2F (/) / %25 (%) 等
        if (path.contains("%3A") || path.contains("%3a") ||
            path.contains("%2F") || path.contains("%2f") ||
            path.contains("%25")) {
            try {
                path = java.net.URLDecoder.decode(path, "UTF-8")
            } catch (_: Exception) { /* 解码失败就用原值 */ }
        }

        // 去掉各种 SAF 前缀，只保留可读的相对路径
        path = when {
            path.startsWith("/document/primary:") -> path.removePrefix("/document/primary:")
            path.startsWith("/document/") -> path.removePrefix("/document/")
            path.startsWith("/tree/") -> path.substringAfter("/tree/").substringBefore("/document/")
            path.startsWith("document:") -> path.removePrefix("document:")
            else -> path
        }

        // 如果 path 里没有 /，说明是系统 ID（msf:123 / image:456 / video:789 / raw:xxx / download:xxx）
        // 或纯文件名，回退到 DISPLAY_NAME 更清晰
        if (!path.contains("/")) return Pair(name, name)

        return Pair(name, path)
    }

    private fun buildOutput(
        context: Context, projectName: String, rootNode: FileNode, 
        outputFormat: String, exportMode: String, promptMode: String, softExcludes: Set<String>, maxFileSizeKb: Int, showGlobalFileSize: Boolean,
        godotVersion: String, customPromptContent: String = "", customPromptTitle: String = "",
        binaryFiles: MutableList<String> = mutableListOf(),
        forceIncludeBinary: Boolean = false,
        configPlatform: String = "GODOT",
        explorePrompt: Boolean = true,
        onMergeProgress: ((current: Int, total: Int) -> Unit)? = null,
        onFileStart: ((currentFile: String) -> Unit)? = null,
        forceIncludePaths: Set<String> = emptySet()
    ): String {
        val sb = StringBuilder()
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        
        if (exportMode == "PROJECT_CONFIG") {
            var totalConfig = 0
            fun countConfigs(node: FileNode) {
                if (!node.isDir) {
                    if (shouldExtractConfigFile(node.name, configPlatform)) totalConfig++
                } else {
                    node.children.forEach { countConfigs(it) }
                }
            }
            countConfigs(rootNode)
            onMergeProgress?.invoke(0, totalConfig)
            var configCount = 0

            if (outputFormat == "XML") {
                sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<project name=\"$projectName\" godot_version=\"$godotVersion\" generated=\"$date\">\n")
                sb.append("  <files>\n")
                fun extractConfigs(node: FileNode, path: String) {
                    if (!node.isDir) {
                        val ext = node.name.substringAfterLast(".").lowercase()
                        if (shouldExtractConfigFile(node.name, configPlatform)) {
                            val relPath = if (path.isEmpty()) node.name else "$path/${node.name}"
                            val sizeAttr = if (showGlobalFileSize) " size=\"${formatSize(node.size)}\"" else ""
                            val lang = getLang(ext)
                            val langAttr = if (lang.isNotEmpty()) " language=\"$lang\"" else ""
                            try {
                                val rawText = context.contentResolver.openInputStream(node.uri)?.bufferedReader()?.use { it.readText() } ?: ""
                                val text = rawText.replace("]]>", "]]]]><![CDATA[>")
                                sb.append("    <file path=\"$relPath\"$langAttr$sizeAttr>\n      <![CDATA[\n$text\n]]>\n    </file>\n")
                            } catch (e: Exception) {}
                            configCount++
                            onMergeProgress?.invoke(configCount, totalConfig)
                        }
                    } else {
                        val newPath = if (path.isEmpty()) node.name else "$path/${node.name}"
                        node.children.sortedBy { it.name.lowercase() }.forEach { extractConfigs(it, newPath) }
                    }
                }
                rootNode.children.sortedBy { it.name.lowercase() }.forEach { extractConfigs(it, "") }
                sb.append("  </files>\n")
            } else {
                sb.append("# 项目配置 (核心设置文件)\n\n> 生成时间: $date\n\n")
                fun extractConfigs(node: FileNode, path: String) {
                    if (!node.isDir) {
                        val ext = node.name.substringAfterLast(".").lowercase()
                        if (shouldExtractConfigFile(node.name, configPlatform)) {
                            val relPath = if (path.isEmpty()) node.name else "$path/${node.name}"
                            val sizeStr = if (showGlobalFileSize) " (${formatSize(node.size)})" else ""
                            try {
                                val text = context.contentResolver.openInputStream(node.uri)?.bufferedReader()?.use { it.readText() } ?: ""
                                sb.append("### $relPath$sizeStr\n\n```ini\n$text\n```\n\n")
                            } catch (e: Exception) {}
                            configCount++
                            onMergeProgress?.invoke(configCount, totalConfig)
                        }
                    } else {
                        val newPath = if (path.isEmpty()) node.name else "$path/${node.name}"
                        node.children.sortedBy { it.name.lowercase() }.forEach { extractConfigs(it, newPath) }
                    }
                }
                rootNode.children.sortedBy { it.name.lowercase() }.forEach { extractConfigs(it, "") }
            }
            if (promptMode != "NONE" && explorePrompt) {
                val ep = buildExplorePrompt()
                if (outputFormat == "XML") {
                    sb.append("  <prompt>\n    <![CDATA[\n").append(ep).append("\n]]>\n  </prompt>\n")
                } else {
                    sb.append(ep.replace("##", "").replace("**", ""))
                }
            }
            if (outputFormat == "XML") sb.append("</project>")
            return sb.toString()
        }

        if (outputFormat == "XML") {
            sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<project name=\"$projectName\" godot_version=\"$godotVersion\" generated=\"$date\">\n")
            
            sb.append("  <structure>\n    <![CDATA[\n")
            sb.append(buildTree(rootNode, showGlobalFileSize = showGlobalFileSize).lines().joinToString("\n") { "    $it" })
            sb.append("\n    ]]>\n  </structure>\n")
            
            if (exportMode == "FULL_EXPORT") {
                sb.append("  <files>\n")
                var xmlFileIndex = 0
                val xmlTotalFiles = countFiles(rootNode)
                onMergeProgress?.invoke(0, xmlTotalFiles)
                fun extractXml(node: FileNode, path: String) {
                    if (!node.isDir) {
                        xmlFileIndex++
                        val relPath = if (path.isEmpty()) node.name else "$path/${node.name}"
                        val ext = node.name.substringAfterLast(".").lowercase()
                        val mergedSoftExcludes = softExcludes + activeDefaultSoft()
                        val isForceInc = isForceIncluded(relPath, forceIncludePaths)
                        val isSoftFiltered = !isForceInc && (
                            mergedSoftExcludes.contains(".$ext")
                                || mergedSoftExcludes.contains(ext)
                                || isTempSoftMatch(relPath, mergedSoftExcludes)
                        )
                        
                        val sizeAttr = if (showGlobalFileSize) " size=\"${formatSize(node.size)}\"" else ""
                        val lang = getLang(ext)
                        val langAttr = if (lang.isNotEmpty()) " language=\"$lang\"" else ""
                        sb.append("    <file path=\"$relPath\"$langAttr$sizeAttr>\n")
                        if (isSoftFiltered) {
                            sb.append("      <![CDATA[\n[内容已省略：命中软排除规则]\n]]>\n")
                        } else if (node.size > maxFileSizeKb * 1024L) {
                            sb.append("      <![CDATA[\n[内容已省略：文件超限]\n]]>\n")
                        } else {
                            val forceExtract = isForceInc || forceIncludeBinary
                            val rawText = if (forceExtract) readTextForceInclude(context, node.uri, node.size)
                                          else readTextIfNotBinary(context, node.uri, node.size)
                            if (rawText == null) {
                                binaryFiles.add(relPath)
                                sb.append("      <![CDATA[\n[二进制资源已省略]\n]]>\n")
                            } else {
                                val text = rawText.replace("]]>", "]]]]><![CDATA[>")
                                sb.append("      <![CDATA[\n$text\n]]>\n")
                            }
                        }
                        sb.append("    </file>\n")
                        onMergeProgress?.invoke(xmlFileIndex, xmlTotalFiles)
                    } else {
                        val newPath = if (path.isEmpty()) node.name else "$path/${node.name}"
                        node.children.sortedBy { it.name.lowercase() }.forEach { extractXml(it, newPath) }
                    }
                }
                rootNode.children.sortedBy { it.name.lowercase() }.forEach { extractXml(it, "") }
                sb.append("  </files>\n")
            }
            
            if (promptMode != "NONE" && (exportMode == "FULL_EXPORT" || explorePrompt)) {
                val prompt = if (exportMode == "FULL_EXPORT")
                    buildPrompt(promptMode, godotVersion, context, customPromptContent, customPromptTitle)
                else
                    buildExplorePrompt()
                sb.append("  <prompt>\n    <![CDATA[\n").append(prompt).append("\n]]>\n  </prompt>\n")
            }
            sb.append("</project>")
            return sb.toString()
        }

        val isMd = (outputFormat == "MARKDOWN")
        if (isMd) {
            sb.append("# 项目: $projectName\n\n")
            sb.append("> 生成时间: $date\n\n")
            if (exportMode == "DIR_ONLY") sb.append("*本文档仅包含项目的目录结构。*\n\n") else sb.append("*本文档包含目录结构与文件内容。*\n\n")
        } else {
            sb.append("项目: $projectName\n")
            sb.append("生成时间: $date\n\n")
        }

        if (exportMode == "DIR_ONLY" || exportMode == "FULL_EXPORT") {
            if (isMd) sb.append("## 目录结构\n\n```\n")
            else sb.append("--- 目录结构 ---\n\n")
            if (exportMode == "DIR_ONLY") {
                val totalForTree = countFiles(rootNode)
                var treeFileCount = 0
                onMergeProgress?.invoke(0, totalForTree)
                sb.append(buildTree(rootNode, showGlobalFileSize = showGlobalFileSize) {
                    treeFileCount++
                    onMergeProgress?.invoke(treeFileCount, totalForTree)
                })
            } else {
                sb.append(buildTree(rootNode, showGlobalFileSize = showGlobalFileSize))
            }
            if (isMd) sb.append("\n```\n\n") else sb.append("\n\n")
        }

        if (exportMode == "FULL_EXPORT") {
            if (isMd) sb.append("## 文件内容\n\n")
            else sb.append("--- 文件内容 ---\n\n")
            
            var fileIndex = 0
            val totalFiles = countFiles(rootNode)
            onMergeProgress?.invoke(0, totalFiles)

            fun extractContent(node: FileNode, path: String) {
                if (!node.isDir) {
                    fileIndex++
                    val relPath = if (path.isEmpty()) node.name else "$path/${node.name}"
                    onFileStart?.invoke(relPath)
                    val ext = node.name.substringAfterLast(".").lowercase()
                    val isForceInc = isForceIncluded(relPath, forceIncludePaths)
                    val mergedSoftExcludes = softExcludes + activeDefaultSoft()
                    val isSoftFiltered = !isForceInc && (
                        mergedSoftExcludes.contains(".$ext")
                            || mergedSoftExcludes.contains(ext)
                            || isTempSoftMatch(relPath, mergedSoftExcludes)
                    )
                    
                    val sizeStr = if (showGlobalFileSize) " (${formatSize(node.size)})" else ""
                    if (isMd) sb.append("### [$fileIndex/$totalFiles] $projectName/$relPath$sizeStr\n\n")
                    else sb.append("[$fileIndex/$totalFiles] $projectName/$relPath$sizeStr\n\n")
                    
                    if (isSoftFiltered) {
                        sb.append("> **[内容已省略]** 此处存在软排除规则过滤。\n\n")
                    } else if (node.size > maxFileSizeKb * 1024L) {
                        sb.append("> **[内容超限已忽略]** 文件大小 ${formatSize(node.size)}，超过设定上限 ${maxFileSizeKb} KB。\n\n")
                    } else {
                        val forceExtract = isForceInc || forceIncludeBinary
                        val text = if (forceExtract) readTextForceInclude(context, node.uri, node.size)
                                   else readTextIfNotBinary(context, node.uri, node.size)
                        when {
                            text != null -> {
                                if (isMd) sb.append("```${getLang(ext)}\n").append(text).append("\n```\n\n")
                                else sb.append(text).append("\n\n")
                            }
                            else -> {
                                binaryFiles.add(relPath)
                                sb.append("> **[内容已省略]** 此处存在二进制资源文件。\n\n")
                            }
                        }
                        onMergeProgress?.invoke(fileIndex, totalFiles)
                    }
                } else {
                    val newPath = if (path.isEmpty()) node.name else "$path/${node.name}"
                    node.children.sortedBy { it.name.lowercase() }.forEach { extractContent(it, newPath) }
                }
            }
            rootNode.children.sortedBy { it.name.lowercase() }.forEach { extractContent(it, "") }
        }

        if (promptMode != "NONE" && (exportMode == "FULL_EXPORT" || explorePrompt)) {
            val prompt = if (exportMode == "FULL_EXPORT")
                buildPrompt(promptMode, godotVersion, context, customPromptContent, customPromptTitle)
            else
                buildExplorePrompt()
            if (prompt.isNotBlank()) {
                if (isMd) sb.append(prompt)
                else sb.append(prompt.replace("##", "").replace("**", ""))
            }
        }
        return sb.toString()
    }

    private fun shouldExtractConfigFile(fileName: String, configPlatform: String): Boolean {
        return when (configPlatform) {
            "APP" -> {
                val lower = fileName.lowercase()
                lower == "build.gradle" ||
                lower == "build.gradle.kts" ||
                lower == "settings.gradle" ||
                lower == "settings.gradle.kts" ||
                lower == "gradle.properties" ||
                lower == "gradle-wrapper.properties" ||
                lower == "androidmanifest.xml" ||
                lower == "proguard-rules.pro" ||
                lower == "local.properties"
            }
            else -> {
                val lower = fileName.lowercase()
                val ext = fileName.substringAfterLast(".").lowercase()
                lower == "project.godot" ||
                lower == "project.binary" ||
                lower == "export_presets.cfg" ||
                lower == "override.cfg" ||
                ext == "godot" ||
                ext == "cfg"
            }
        }
    }


    /**
     * 一次开流读取文本内容。null = 命中二进制（含 0x00 且无 BOM），否则为文本。
     * 相比 isBinaryFile() + 再次 openInputStream 读全文，只打开一次 IO 流。
     */
    private fun readTextIfNotBinary(context: Context, uri: Uri, size: Long): String? {
        if (size == 0L) return ""
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val first = ByteArray(1024)
                val firstRead = input.read(first)
                if (firstRead <= 0) return@use ""

                val isBom = (firstRead >= 3 &&
                    first[0] == 0xEF.toByte() && first[1] == 0xBB.toByte() && first[2] == 0xBF.toByte()) ||
                    (firstRead >= 2 && (
                        (first[0] == 0xFF.toByte() && first[1] == 0xFE.toByte()) ||
                        (first[0] == 0xFE.toByte() && first[1] == 0xFF.toByte())
                    ))
                if (!isBom) {
                    for (i in 0 until firstRead) {
                        if (first[i] == 0.toByte()) return@use null
                    }
                }

                val baos = java.io.ByteArrayOutputStream()
                baos.write(first, 0, firstRead)
                val chunk = ByteArray(8192)
                while (true) {
                    val r = input.read(chunk)
                    if (r <= 0) break
                    baos.write(chunk, 0, r)
                }
                baos.toString("UTF-8")
            }
        } catch (_: Exception) { null }
    }

    /**
     * 匹配预览里的临时软排除路径。只匹配"完整相对路径"形式（"src" 或 "src/a.gd"），
     * 不做后缀匹配（后缀匹配由调用处的 contains(".$ext") 处理）。
     * "src" 命中时会连带匹配 "src/xxx"。
     */
    private fun isTempSoftMatch(relPath: String, rules: Set<String>): Boolean {
        for (r in rules) {
            if (r.isBlank()) continue
            if (r.startsWith(".") || r.endsWith("/")) continue
            if (relPath == r || relPath.startsWith("$r/")) return true
        }
        return false
    }

    private fun isForceIncluded(relPath: String, forcePaths: Set<String>): Boolean {
        if (forcePaths.isEmpty()) return false
        for (p in forcePaths) {
            if (p.isBlank()) continue
            if (relPath == p || relPath.startsWith("$p/")) return true
        }
        return false
    }

    private fun readTextForceInclude(context: Context, uri: Uri, size: Long): String? {
        if (size == 0L) return ""
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val baos = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val r = input.read(chunk)
                    if (r <= 0) break
                    baos.write(chunk, 0, r)
                }
                baos.toString("ISO-8859-1")
            }
        } catch (_: Exception) { null }
    }

    private fun buildTree(
        node: FileNode,
        prefix: String = "",
        showGlobalFileSize: Boolean = false,
        onFileProcessed: (() -> Unit)? = null
    ): String {
        val sb = StringBuilder()
        if (prefix.isEmpty()) sb.append("└── 📁 ${node.name}\n")
        val children = node.children.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
        children.forEachIndexed { i, child ->
            val isLast = i == children.size - 1
            val conn = if (isLast) "└── " else "├── "
            val icon = if (child.isDir) "📁" else "📄"
            val actualPrefix = if (prefix.isEmpty()) "    " else prefix

            val sizeStr = if (showGlobalFileSize && !child.isDir) " (${formatSize(child.size)})" else ""
            sb.append("$actualPrefix$conn$icon ${child.name}$sizeStr\n")

            if (child.isDir) {
                val nextPrefix = actualPrefix + if (isLast) "    " else "│   "
                sb.append(buildTree(child, nextPrefix, showGlobalFileSize, onFileProcessed))
            } else {
                onFileProcessed?.invoke()
            }
        }
        return sb.toString()
    }

    private fun countFiles(node: FileNode): Int {
        var count = 0
        if (!node.isDir) count++
        node.children.forEach { count += countFiles(it) }
        return count
    }

    private fun getLang(ext: String): String = when (ext.lowercase()) {
        "kt", "kts" -> "kotlin"
        "java" -> "java"
        "py" -> "python"
        "gd" -> "gdscript"
        "c" -> "c"
        "cpp", "cc", "cxx", "h", "hpp" -> "cpp"
        "cs" -> "csharp"
        "js", "mjs" -> "javascript"
        "ts" -> "typescript"
        "jsx" -> "jsx"
        "tsx" -> "tsx"
        "go" -> "go"
        "rs" -> "rust"
        "swift" -> "swift"
        "php" -> "php"
        "rb" -> "ruby"
        "lua" -> "lua"
        "dart" -> "dart"
        "r" -> "r"
        "sh", "bash" -> "bash"
        "zsh" -> "zsh"
        "bat", "cmd" -> "bat"
        "ps1" -> "powershell"
        "html", "htm" -> "html"
        "css" -> "css"
        "scss" -> "scss"
        "less" -> "less"
        "xml", "svg" -> "xml"
        "md", "markdown" -> "markdown"
        "txt" -> "text"
        "json" -> "json"
        "yaml", "yml" -> "yaml"
        "toml" -> "toml"
        "ini", "cfg", "properties", "godot", "tscn", "tres", "import", "uid" -> "ini"
        "sql" -> "sql"
        "gradle" -> "groovy"
        "glsl", "frag", "vert", "gdshader" -> "glsl"
        "shader", "hlsl" -> "hlsl"
        "obj", "mtl" -> "wavefront"
        else -> ""
    }

        fun buildPrompt(mode: String, version: String, context: Context? = null, customPromptContent: String = "", customPromptTitle: String = ""): String {
        if (mode == "NONE") return ""

        if (mode == "CUSTOM") {
            val sb = StringBuilder()
            sb.append("---\n## 自定义提示词")
            if (customPromptTitle.isNotBlank()) sb.append("：").append(customPromptTitle)
            sb.append("\n\n")
            if (customPromptContent.isBlank()) {
                sb.append("> **[自定义提示词为空]** 请在设置中通过「添加提示词」录入内容。")
            } else {
                sb.append(customPromptContent)
            }
            appendClosingSections(sb)
            return sb.toString()
        }

        val gdPrompt = """
            ---
            ## AI 提示（Godot 项目）

            你已收到一个 Godot 项目的部分源码。

            ### 工作方式
            根据用户需求直接完成任务：输出一个可在项目根目录运行的 Python 脚本（默认 patch.py），由用户执行来修改/创建文件，并让用户把运行结果反馈给你。不要只给代码片段让用户手动粘贴，把想做的改动都写进脚本里。

            不要主动编译 / 构建项目，改完文件把改动告诉用户即可，由用户自己编译验证。
            脚本生成的备份 / 临时文件不要放在会被编译的区域里，否则会编译报错。

            ### 读写铁律
            1. 必须用 pathlib.Path 定位项目根：ROOT = Path(__file__).resolve().parent
            2. 必须用下面的安全原子写入（Godot 有文件监视器，直接覆写会读到半截文件导致缓存报错）：

            def safe_write(rel_path: str, content: str) -> None:
                p = ROOT / rel_path
                p.parent.mkdir(parents=True, exist_ok=True)
                tmp = p.with_suffix(p.suffix + ".tmp")
                tmp.write_text(content, encoding="utf-8", newline="\n")
                tmp.replace(p)

            3. 读写统一 UTF-8、换行 \n。
            4. 目标文件 ≤ 300 行：直接输出完整新文件用 safe_write() 覆盖（最可靠）。超过 300 行：用函数级替换，按缩进定位函数边界；禁止 str.replace / re.sub 匹配多行 GDScript（缩进或引号一处不一致就会失败或改错）。替换函数自己实现并保证可靠。

            ### Godot 红线
            - GDScript 缩进是 Tab，严禁空格；Python 里拼装 GDScript 时每一级缩进都用 \t。
            - 只用 Godot 4.x API，严禁 3.x 旧 API（如 KinematicBody、instance()）；资源路径用 res://。
            - 函数级替换时，新函数体从 func 行写起、不带上方注解（@rpc/@onready/@export 等会原样保留，写了就重复报错）；要改注解只能整文件覆盖。
            - 改配置类文件（project.godot / export_presets.cfg）→ 提醒用户清 .godot/ 并完全重启编辑器；改 .gd / .tscn → 保存即生效，不要误报要清缓存。

            ### 失败处理
            如果脚本运行失败或结果不对，不要盲目给第二个脚本：先输出诊断（可能的失败原因 + 打算修改位置前后几行的实际内容），让用户核对确认后，再给修正脚本。

            ### 用户需求
            请仔细阅读上述项目结构及代码，等待用户的具体修改需求。
        """.trimIndent()

        val appPrompt = """
            ---
            ## AI 提示（Android 项目）

            你已收到一个 Android 项目的部分源码。

            ### 工作方式
            根据用户需求直接完成任务：输出一个可在项目根目录运行的 Python 脚本（默认 patch.py），由用户执行来修改/创建文件，并让用户把运行结果反馈给你。不要只给代码片段让用户手动粘贴，把想做的改动都写进脚本里。

            不要主动编译 / 构建项目，改完文件把改动告诉用户即可，由用户自己编译验证。
            脚本生成的备份 / 临时文件不要放在会被编译的区域里，否则会编译报错。

            ### 读写铁律
            1. 必须用 pathlib.Path 定位项目根：ROOT = Path(__file__).resolve().parent
            2. 必须用下面的安全原子写入（避免 IDE 读到半截文件）：

            def safe_write(rel_path: str, content: str) -> None:
                p = ROOT / rel_path
                p.parent.mkdir(parents=True, exist_ok=True)
                tmp = p.with_suffix(p.suffix + ".tmp")
                tmp.write_text(content, encoding="utf-8", newline="\n")
                tmp.replace(p)

            3. 读写统一 UTF-8（中文字符出现 ? 或乱码即视为失败）、换行 \n。
            4. 目标文件 ≤ 300 行：直接输出完整新文件用 safe_write() 覆盖（最可靠）。超过 300 行：用方法级替换，按缩进定位方法边界；禁止 str.replace / re.sub 匹配多行 Java/Kotlin 代码。替换函数自己实现并保证可靠。

            ### Android 红线
            - Java/Kotlin 缩进是 4 空格，严禁 Tab；Python 里拼装代码时每一级缩进都用 4 空格。
            - 方法级替换时，新方法体从签名行写起、不带上方注解（@Override/@JvmStatic 等会原样保留，写了就重复报错）；要改注解只能整文件覆盖。
            - 改 AndroidManifest.xml / build.gradle / res/ 资源后，提醒用户 Sync / Clean / 重装 APK；改 .java / .kt 保存即生效，不要误报要清缓存。

            ### 失败处理
            如果脚本运行失败或结果不对，不要盲目给第二个脚本：先输出诊断（可能的失败原因 + 打算修改位置前后几行的实际内容），让用户核对确认后，再给修正脚本。

            ### 用户需求
            请仔细阅读上述项目结构及代码，等待用户的具体 App 开发需求。
        """.trimIndent()

        val pyPrompt = """
            ---
            ## AI 提示

            你已收到一个项目的部分源码。

            ### 工作方式
            根据用户需求直接完成任务：输出一个可在项目根目录运行的 Python 脚本（默认 patch.py），由用户执行来修改/创建文件，并让用户把运行结果反馈给你。不要只给代码片段让用户手动粘贴，把想做的改动都写进脚本里。


            ### 读写铁律
            1. 必须用 pathlib.Path 定位项目根：ROOT = Path(__file__).resolve().parent
            2. 必须用下面的安全原子写入：

            def safe_write(rel_path: str, content: str) -> None:
                p = ROOT / rel_path
                p.parent.mkdir(parents=True, exist_ok=True)
                tmp = p.with_suffix(p.suffix + ".tmp")
                tmp.write_text(content, encoding="utf-8", newline="\n")
                tmp.replace(p)

            3. 读写统一 UTF-8、换行 \n。
            4. 目标文件的缩进风格（Tab / 2 空格 / 4 空格）改前先看几行确认，不要硬编码；拼装目标语言代码时按其原有风格缩进。
            5. 目标文件 ≤ 300 行：直接输出完整新文件用 safe_write() 覆盖（最可靠）。超过 300 行：用函数级替换，按缩进定位边界；禁止 str.replace / re.sub 匹配多行代码。替换函数自己实现并保证可靠。

            ### 失败处理
            如果脚本运行失败或结果不对，不要盲目给第二个脚本：先输出诊断（可能的失败原因 + 打算修改位置前后几行的实际内容），让用户核对确认后，再给修正脚本。

            ### 用户需求
            请仔细阅读上述项目结构及代码，等待用户的具体修改需求。
        """.trimIndent()

        val sb = StringBuilder()
        when (mode) {
            "TUB_GD" -> sb.append(gdPrompt)
            "TUB_APP" -> sb.append(appPrompt)
            else -> sb.append(pyPrompt)
        }
        appendClosingSections(sb)
        return sb.toString()
    }


    private fun appendClosingSections(sb: StringBuilder) {
        sb.append("### 计划清单\n")
        sb.append("始终维护一个计划清单，每次回答的结尾给出小结：✅ 已完成 / 🔄 进行中 / ⬜ 待办。用户中途确认的新需求加入清单，并在下次小结中标注「新增」；脚本报错、运行结果反馈属于完成当前计划的一部分，直接处理并更新清单，不要当作新计划重新开始。\n\n")
    }

    private fun buildExplorePrompt(): String {
        val sb = StringBuilder()
        sb.append("---\n## AI 提示\n\n")
        sb.append("可以根据用户需求自行判断是否需要获取项目文件的大概内容。如果需要，可以输出一个可在项目根目录运行的 Python 脚本，读取相关文件并打印内容或片段（也可以只读文件开头了解概况），标注文件路径，用户运行后把输出复制回来即可。单次打印总量建议不超过 40000 字符，范围不确定时可以分多轮逐步进行。\n\n")
        appendClosingSections(sb)
        return sb.toString()
    }

}
