package com.tub.code.md.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tub.code.md.FileTreeItem
import com.tub.code.md.utils.SourceMergeUtils

private enum class NodeState { Normal, Soft, Hard, ForceInclude }

private val SoftColor = Color(0xFFF9A825)
private val HardColor = Color(0xFFE53935)

private data class TreeRowData(
    val node: FileTreeItem,
    val depth: Int,
    val ancestorIsLast: List<Boolean>,
)

@Composable
fun FileTreePreviewScreen(
    projectName: String,
    tree: FileTreeItem,
    globalSoft: Set<String>,
    globalHard: Set<String>,
    isExporting: Boolean = false,
    progress: Pair<Int, Int> = 0 to 0,
    loadingNodePath: String? = null,
    exportPhase: String = "",
    exportDetail: String = "",
    onExpandNode: (String) -> Unit = {},
    onConfirm: (tempSoft: Set<String>, tempHard: Set<String>, forceInclude: Set<String>) -> Unit,
    onCancel: () -> Unit,
) {
    val explicitMap = remember { mutableStateMapOf<String, NodeState>() }
    val expandedState = remember { mutableStateMapOf<String, Boolean>() }
    var showForceIncludeConfirm by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<Triple<Set<String>, Set<String>, Set<String>>?>(null) }

    fun ruleState(node: FileTreeItem): NodeState {
        return if (!node.isDir) {
            when {
                isMatchedByRule(node.relativePath, false, globalHard) -> NodeState.Hard
                isMatchedByRule(node.relativePath, false, globalSoft) -> NodeState.Soft
                else -> NodeState.Normal
            }
        } else {
            when {
                isMatchedByRule(node.relativePath, true, globalHard) -> NodeState.Hard
                isMatchedByRule(node.relativePath, true, globalSoft) -> NodeState.Soft
                else -> NodeState.Normal
            }
        }
    }

    fun getEffectiveState(node: FileTreeItem): NodeState {
        explicitMap[node.relativePath]?.let { return it }
        if (node.isDir && node.childrenLoaded && node.children.isNotEmpty()) {
            val ss = node.children.map { getEffectiveState(it) }
            val f = ss.firstOrNull() ?: NodeState.Normal
            if (ss.all { it == f }) return f
            return NodeState.Normal
        }
        return ruleState(node)
    }

    fun resetAll() { explicitMap.clear() }

    fun computeOriginalState(node: FileTreeItem): NodeState {
        if (!node.isDir) return ruleState(node)
        if (!node.childrenLoaded || node.children.isEmpty()) return ruleState(node)
        val ss = node.children.map { computeOriginalState(it) }
        val f = ss.firstOrNull() ?: NodeState.Normal
        return if (ss.all { it == f }) f else NodeState.Normal
    }

    fun pruneExplicitMap() {
        if (explicitMap.isEmpty()) return
        val toRemove = mutableListOf<String>()
        fun check(node: FileTreeItem) {
            val explicit = explicitMap[node.relativePath]
            if (explicit != null) {
                val original = computeOriginalState(node)
                if (explicit == original) toRemove.add(node.relativePath)
            }
            node.children.forEach { check(it) }
        }
        tree.children.forEach { check(it) }
        toRemove.forEach { explicitMap.remove(it) }
    }

    fun setSubtree(target: FileTreeItem, newState: NodeState) {
        fun down(node: FileTreeItem) {
            val effRule = ruleState(node)
            when (newState) {
                NodeState.Normal -> explicitMap.remove(node.relativePath)
                NodeState.ForceInclude -> {
                    if (effRule == NodeState.Soft || effRule == NodeState.Hard) {
                        explicitMap[node.relativePath] = NodeState.ForceInclude
                    } else {
                        explicitMap.remove(node.relativePath)
                    }
                }
                NodeState.Soft -> {
                    if (effRule == NodeState.Soft) explicitMap.remove(node.relativePath)
                    else explicitMap[node.relativePath] = NodeState.Soft
                }
                NodeState.Hard -> {
                    if (effRule == NodeState.Hard) explicitMap.remove(node.relativePath)
                    else explicitMap[node.relativePath] = NodeState.Hard
                }
            }
            node.children.forEach { down(it) }
        }
        down(target)
        pruneExplicitMap()
    }

    fun toggleSoft(node: FileTreeItem) {
        val cur = getEffectiveState(node)
        if (cur == NodeState.Soft) setSubtree(node, NodeState.ForceInclude)
        else setSubtree(node, NodeState.Soft)
    }

    fun toggleHard(node: FileTreeItem) {
        val cur = getEffectiveState(node)
        if (cur == NodeState.Hard) setSubtree(node, NodeState.ForceInclude)
        else setSubtree(node, NodeState.Hard)
    }

    val hasChanges = explicitMap.isNotEmpty()

    val rows: List<TreeRowData> = buildList {
        fun walk(node: FileTreeItem, depth: Int, ancestors: List<Boolean>) {
            val sorted = node.children.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
            add(TreeRowData(node, depth, ancestors))
            if (node.isDir && (expandedState[node.relativePath] ?: false)) {
                sorted.forEachIndexed { i, c ->
                    walk(c, depth + 1, ancestors + (i == sorted.size - 1))
                }
            }
        }
        val sorted = tree.children.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
        sorted.forEachIndexed { i, c -> walk(c, 0, listOf(i == sorted.size - 1)) }
    }

    if (showForceIncludeConfirm) {
        val p = pendingExport
        AlertDialog(
            onDismissRequest = { showForceIncludeConfirm = false; pendingExport = null },
            title = { Text("确认包含原始内容？") },
            text = {
                Column {
                    Text(
                        "你手动取消了 ${p?.third?.size ?: 0} 个默认排除项的排除规则：",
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
                            items((p?.third ?: emptySet()).toList()) { path ->
                                Text(
                                    "· $path",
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
                        "这些文件原本被软排除规则排除（如 .png / .mp3 等）。继续导出会包含它们的原始字节内容，可能导致：",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "· 文档中出现乱码\n" +
                        "· 导出文件体积膨胀\n" +
                        "· AI 读取时理解混乱",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.padding(start = 8.dp)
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
                    val triple = pendingExport
                    showForceIncludeConfirm = false
                    pendingExport = null
                    if (triple != null) onConfirm(triple.first, triple.second, triple.third)
                }) {
                    Text(
                        "仍然包含并导出",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showForceIncludeConfirm = false; pendingExport = null }) {
                    Text("返回修改")
                }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 16.dp, bottom = 4.dp)
            ) {
                IconButton(onClick = onCancel, enabled = !isExporting) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground)
                }
                Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                    Text("预览文件树", color = MaterialTheme.colorScheme.onBackground, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(projectName, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Text(
                "眼睛 = 软排除；三横 = 硬排除；再次点击已排除项 = 强制包含（会包含原始字节内容）；点文件夹连带整个子树；本次操作只对这一次导出生效。",
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                items(rows, key = { it.node.relativePath }) { row ->
                    val eff = getEffectiveState(row.node)
                    val isLoadingThis = loadingNodePath == row.node.relativePath
                    RowItem(
                        node = row.node,
                        depth = row.depth,
                        ancestors = row.ancestorIsLast,
                        eff = eff,
                        expanded = expandedState[row.node.relativePath] ?: false,
                        loadingChildren = isLoadingThis,
                        onExpand = {
                            if (isExporting) return@RowItem
                            val rel = row.node.relativePath
                            val wasExpanded = expandedState[rel] ?: false
                            expandedState[rel] = !wasExpanded
                            if (!wasExpanded && row.node.isDir && !row.node.childrenLoaded) {
                                onExpandNode(rel)
                            }
                        },
                        onSoft = { if (!isExporting) toggleSoft(row.node) },
                        onHard = { if (!isExporting) toggleHard(row.node) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !isExporting,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("取消") }

                if (hasChanges && !isExporting) {
                    OutlinedButton(
                        onClick = { resetAll() },
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("重置")
                    }
                }

                Button(
                    onClick = {
                        val ts = mutableSetOf<String>()
                        val th = mutableSetOf<String>()
                        val fi = mutableSetOf<String>()
                        explicitMap.forEach { (path, state) ->
                            when (state) {
                                NodeState.Soft -> ts.add(path)
                                NodeState.Hard -> th.add(path)
                                NodeState.ForceInclude -> fi.add(path)
                                else -> {}
                            }
                        }
                        if (fi.isNotEmpty()) {
                            pendingExport = Triple(ts, th, fi)
                            showForceIncludeConfirm = true
                        } else {
                            onConfirm(ts, th, fi)
                        }
                    },
                    enabled = !isExporting,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("确认导出", fontWeight = FontWeight.Bold)
                }
            }
        }

        if (isExporting) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.78f))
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
                        if (exportPhase.isNotBlank()) exportPhase else "正在处理，请稍候...",
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (exportDetail.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            exportDetail,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (progress.second > 0) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "已完成 ${progress.first} / ${progress.second} 个文件",
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        val fraction = (progress.first.toFloat() / progress.second.toFloat()).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .width(220.dp)
                                .height(6.dp)
                                .background(
                                    MaterialTheme.colorScheme.onBackground.copy(alpha = 0.15f),
                                    RoundedCornerShape(3.dp)
                                )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fraction)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp))
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowItem(
    node: FileTreeItem,
    depth: Int,
    ancestors: List<Boolean>,
    eff: NodeState,
    expanded: Boolean,
    loadingChildren: Boolean,
    onExpand: () -> Unit,
    onSoft: () -> Unit,
    onHard: () -> Unit,
) {
    val tint = MaterialTheme.colorScheme.onSurface
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(44.dp).padding(end = 8.dp)
    ) {
        for (i in 0 until depth) {
            Box(modifier = Modifier.width(16.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                if (i < ancestors.size && !ancestors[i]) {
                    Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(tint.copy(alpha = 0.18f)))
                }
            }
        }

        Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (node.isDir) {
                if (loadingChildren) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    val icon = if (expanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight
                    Icon(
                        icon, contentDescription = null,
                        tint = tint.copy(alpha = 0.55f),
                        modifier = Modifier.size(20.dp).clickable { onExpand() }
                    )
                }
            }
        }

        val iconTint = when (eff) {
            NodeState.Soft -> SoftColor
            NodeState.Hard -> HardColor
            NodeState.ForceInclude -> tint.copy(alpha = 0.65f)
            NodeState.Normal -> tint.copy(alpha = 0.65f)
        }
        Icon(
            if (node.isDir) Icons.Default.Folder else Icons.Default.InsertDriveFile,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp)
        )

        Spacer(modifier = Modifier.width(8.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                node.name,
                color = tint.copy(alpha = when (eff) {
                    NodeState.Hard -> 0.4f
                    NodeState.Soft -> 0.75f
                    NodeState.ForceInclude -> 0.95f
                    NodeState.Normal -> 0.95f
                }),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!node.isDir) {
                Text(SourceMergeUtils.formatSize(node.size), color = tint.copy(alpha = 0.4f), fontSize = 10.sp)
            }
        }

        SlashBtn(
            active = eff == NodeState.Soft,
            dimmed = eff == NodeState.Hard,
            activeColor = SoftColor,
            icon = { t, m -> Icon(Icons.Default.Visibility, contentDescription = null, tint = t, modifier = m) },
            onClick = onSoft
        )
        SlashBtn(
            active = eff == NodeState.Hard,
            dimmed = eff == NodeState.Soft,
            activeColor = HardColor,
            icon = { t, m -> Icon(Icons.Default.Menu, contentDescription = null, tint = t, modifier = m) },
            onClick = onHard
        )
    }
}

@Composable
private fun SlashBtn(
    active: Boolean,
    dimmed: Boolean,
    activeColor: Color,
    icon: @Composable (Color, Modifier) -> Unit,
    onClick: () -> Unit,
) {
    val base = MaterialTheme.colorScheme.onSurface
    val tint = when {
        active -> activeColor
        dimmed -> base.copy(alpha = 0.28f)
        else -> base.copy(alpha = 0.65f)
    }

    val progress by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "slash"
    )

    Box(modifier = Modifier.size(40.dp).clickable { onClick() }, contentAlignment = Alignment.Center) {
        icon(tint, Modifier.size(22.dp))
        if (progress > 0.001f) {
            Canvas(modifier = Modifier.size(22.dp)) {
                val w = size.width
                val h = size.height
                val sx = w * 0.05f
                val sy = h * 0.05f
                val ex = w * 0.95f
                val ey = h * 0.95f
                drawLine(
                    color = activeColor,
                    start = Offset(sx, sy),
                    end = Offset(sx + (ex - sx) * progress, sy + (ey - sy) * progress),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

private fun isMatchedByRule(rel: String, isDir: Boolean, rules: Set<String>): Boolean {
    if (rel.isBlank()) return false
    val lowerRel = rel.lowercase()
    val name = lowerRel.substringAfterLast("/")
    val ext = name.substringAfterLast(".")
    for (r in rules) {
        val rule = r.lowercase().trim()
        if (rule.isBlank()) continue
        when {
            rule.endsWith("/") -> {
                if (isDir && name == rule.dropLast(1)) return true
            }
            rule.startsWith(".") -> {
                if (!isDir && ext == rule.drop(1)) return true
            }
            else -> {
                if (!isDir && ext == rule) return true
            }
        }
    }
    return false
}
