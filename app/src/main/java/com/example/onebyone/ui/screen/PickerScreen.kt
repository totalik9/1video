package com.example.onebyone.ui.screen

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.example.onebyone.data.FolderChartNode
import com.example.onebyone.data.PlaybackSource
import com.example.onebyone.data.ResumeStore
import com.example.onebyone.data.ScannedFolder
import com.example.onebyone.data.VideoItem
import com.example.onebyone.data.VideoProgress
import com.example.onebyone.data.VideoSortOrder
import com.example.onebyone.data.buildFolderOrgChart
import com.example.onebyone.data.compareNatural
import com.example.onebyone.data.toHumanSize
import com.example.onebyone.ui.AppIcons
import java.util.Locale

/**
 * Top-level screen:
 *   - Initial start / organizational flow chart: scans Downloads, Movies, and
 *     Documents into a searchable, collapsible Metro tree hierarchy.
 *   - Active folder: searchable, sortable video list with Continue watching,
 *     watched badges, durations, progress bars, repeat/shuffle toggles, and
 *     manual SAF folder picking.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickerScreen(
    items: List<VideoItem>,
    progressMap: Map<Uri, VideoProgress>,
    lastPlayedUri: Uri?,
    currentSource: PlaybackSource?,
    savedFolderName: String?,
    isLoading: Boolean,
    permissionLost: Boolean,
    showingScanView: Boolean,
    isScanning: Boolean,
    hasScanned: Boolean,
    scanPermissionDenied: Boolean,
    scannedFolders: List<ScannedFolder>,
    sortOrder: VideoSortOrder,
    repeatMode: Int,
    shuffleEnabled: Boolean,
    onSortOrderChange: (VideoSortOrder) -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit,
    onOpenScanView: () -> Unit,
    onScanFolders: () -> Unit,
    onSelectScannedFolder: (ScannedFolder) -> Unit,
    onPickFolder: () -> Unit,
    onChangeFolder: () -> Unit,
    onRefresh: () -> Unit,
    onPlayVideo: (VideoItem, List<VideoItem>) -> Unit,
    onPlayAll: (List<VideoItem>) -> Unit,
) {
    val inScanMode = currentSource == null || showingScanView

    // Search & collapse state for org-chart view.
    var folderQuery by remember { mutableStateOf("") }
    var collapsedNodeIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val filteredScannedFolders = remember(scannedFolders, folderQuery) {
        val q = folderQuery.trim()
        if (q.isEmpty()) scannedFolders
        else scannedFolders.filter {
            it.displayPath.contains(q, ignoreCase = true) ||
                it.displayName.contains(q, ignoreCase = true)
        }
    }
    val allChartNodes = remember(filteredScannedFolders) {
        buildFolderOrgChart(filteredScannedFolders)
    }
    val visibleChartNodes = remember(allChartNodes, collapsedNodeIds, folderQuery) {
        if (folderQuery.isNotBlank() || collapsedNodeIds.isEmpty()) {
            allChartNodes
        } else {
            allChartNodes.filterNot { node -> hasCollapsedAncestor(node.id, collapsedNodeIds) }
        }
    }

    // Search & sort state for active folder view.
    var videoQuery by remember(currentSource?.storageKey) { mutableStateOf("") }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val sortedItems = remember(items, progressMap, sortOrder) {
        when (sortOrder) {
            VideoSortOrder.NAME -> items
            VideoSortOrder.DURATION -> items.sortedWith(
                compareByDescending<VideoItem> { item ->
                    item.durationMs.takeIf { it > 0L } ?: (progressMap[item.uri]?.durationMs ?: 0L)
                }.thenComparator { a, b -> compareNatural(a.displayName, b.displayName) }
            )
            VideoSortOrder.SIZE -> items.sortedWith(
                compareByDescending<VideoItem> { it.sizeBytes }
                    .thenComparator { a, b -> compareNatural(a.displayName, b.displayName) }
            )
            VideoSortOrder.UNWATCHED -> items.sortedWith(
                compareBy<VideoItem> { progressMap[it.uri]?.watched == true }
                    .thenComparator { a, b -> compareNatural(a.displayName, b.displayName) }
            )
        }
    }
    val displayedItems = remember(sortedItems, videoQuery) {
        val q = videoQuery.trim()
        if (q.isEmpty()) sortedItems
        else sortedItems.filter { it.displayName.contains(q, ignoreCase = true) }
    }

    // Determine best "Continue" target for the current folder.
    val continueTarget = remember(sortedItems, progressMap, lastPlayedUri) {
        if (sortedItems.isEmpty()) return@remember null
        if (lastPlayedUri != null) {
            val idx = sortedItems.indexOfFirst { it.uri == lastPlayedUri }
            if (idx >= 0) {
                val p = progressMap[lastPlayedUri]
                if (p == null || !p.watched || p.positionMs > ResumeStore.RESUME_THRESHOLD_MS) {
                    return@remember sortedItems[idx]
                }
                // Last played was just finished — continue with the next unwatched video if any.
                val nextUnwatched = sortedItems.drop(idx + 1).firstOrNull {
                    progressMap[it.uri]?.watched != true
                }
                if (nextUnwatched != null) return@remember nextUnwatched
            }
        }
        sortedItems.firstOrNull {
            (progressMap[it.uri]?.positionMs ?: 0L) > ResumeStore.RESUME_THRESHOLD_MS
        } ?: if (sortedItems.any { progressMap[it.uri]?.watched == true }) {
            sortedItems.firstOrNull { progressMap[it.uri]?.watched != true }
        } else {
            null
        }
    }

    val watchedCount = remember(items, progressMap) {
        items.count { progressMap[it.uri]?.watched == true }
    }

    val title = when {
        inScanMode && (hasScanned || isScanning) -> "Playable folders"
        inScanMode -> "1video"
        else -> savedFolderName ?: "1video"
    }
    val subtitle = when {
        inScanMode && isScanning -> "Scanning Downloads, Movies & Documents..."
        inScanMode && hasScanned ->
            "${scannedFolders.size} folder${if (scannedFolders.size == 1) "" else "s"} with videos"
        inScanMode -> "Downloads, Movies & Documents"
        permissionLost -> "Folder access lost"
        isLoading -> "Scanning folder..."
        watchedCount > 0 ->
            "${items.size} video${if (items.size == 1) "" else "s"} · $watchedCount watched"
        else -> "${items.size} video${if (items.size == 1) "" else "s"}"
    }

    val videoListState = rememberLazyListState()
    var lastAutoScrolledSource by remember { mutableStateOf<Uri?>(null) }
    LaunchedEffect(currentSource?.storageKey, sortedItems.size, continueTarget?.uri) {
        val key = currentSource?.storageKey
        if (!inScanMode && key != null && key != lastAutoScrolledSource && sortedItems.isNotEmpty()) {
            val targetIdx = continueTarget?.let { t -> sortedItems.indexOfFirst { it.uri == t.uri } } ?: -1
            if (targetIdx > 0) {
                videoListState.scrollToItem(targetIdx)
            }
            lastAutoScrolledSource = key
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                        )
                    }
                },
                actions = {
                    if (inScanMode && (hasScanned || isScanning)) {
                        IconButton(onClick = onScanFolders, enabled = !isScanning) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "Rescan media folders"
                            )
                        }
                        IconButton(onClick = onPickFolder) {
                            Icon(
                                AppIcons.FolderOpen,
                                contentDescription = "Pick folder manually"
                            )
                        }
                    } else if (!inScanMode) {
                        IconButton(onClick = onRefresh) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "Refresh folder"
                            )
                        }
                        IconButton(onClick = onOpenScanView) {
                            Icon(
                                Icons.Filled.Search,
                                contentDescription = "Open media folder chart"
                            )
                        }
                        IconButton(onClick = onChangeFolder) {
                            Icon(
                                AppIcons.FolderOpen,
                                contentDescription = "Change folder"
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                inScanMode && isScanning -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "Scanning Downloads, Movies, and Documents...",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                inScanMode && !hasScanned -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(horizontal = 32.dp)
                        ) {
                            Text(
                                "Find playable video folders in Downloads, Movies, and Documents, or pick any folder manually.",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                            if (scanPermissionDenied) {
                                Text(
                                    "Video permission is required to scan Downloads, Movies, and Documents.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = onScanFolders,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Search, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Scan media folders")
                            }
                            OutlinedButton(
                                onClick = onPickFolder,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(AppIcons.FolderOpen, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Pick folder manually")
                            }
                        }
                    }
                }
                inScanMode && scannedFolders.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(horizontal = 32.dp)
                        ) {
                            Text(
                                "No folders with video files found in Downloads, Movies, or Documents.",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                            Button(onClick = onScanFolders) {
                                Icon(Icons.Filled.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Scan again")
                            }
                            OutlinedButton(onClick = onPickFolder) {
                                Icon(AppIcons.FolderOpen, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Pick folder manually")
                            }
                        }
                    }
                }
                inScanMode -> {
                    val totalVideos = filteredScannedFolders.sumOf { it.videoCount }
                    val totalDurationMs = filteredScannedFolders.sumOf { it.totalDurationMs }
                    val avgDurationMs = if (totalVideos > 0) totalDurationMs / totalVideos else 0L

                    if (scannedFolders.size >= 4 || folderQuery.isNotEmpty()) {
                        MetroFilterBar(
                            query = folderQuery,
                            placeholder = "Filter folders...",
                            onQueryChange = { folderQuery = it },
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)
                        )
                    }

                    if (filteredScannedFolders.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "No folders match \"$folderQuery\".",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp)
                        ) {
                            item(key = "org_chart_root") {
                                OrgChartRootHeader(
                                    folderCount = filteredScannedFolders.size,
                                    totalVideos = totalVideos,
                                    totalDurationMs = totalDurationMs,
                                    averageDurationMs = avgDurationMs
                                )
                            }
                            items(visibleChartNodes, key = { it.id }) { node ->
                                val isCollapsed = node.id in collapsedNodeIds && folderQuery.isBlank()
                                OrgChartNodeRow(
                                    node = node,
                                    isCollapsed = isCollapsed,
                                    onToggleCollapse = {
                                        collapsedNodeIds = if (node.id in collapsedNodeIds) {
                                            collapsedNodeIds - node.id
                                        } else {
                                            collapsedNodeIds + node.id
                                        }
                                    },
                                    onSelectFolder = onSelectScannedFolder
                                )
                            }
                        }
                    }
                }
                permissionLost -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Text(
                                "Access to this folder was lost or the folder no longer exists.",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                            Button(onClick = onScanFolders) {
                                Icon(Icons.Filled.Search, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Scan media folders")
                            }
                            OutlinedButton(onClick = onChangeFolder) {
                                Icon(AppIcons.FolderOpen, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Pick folder manually")
                            }
                        }
                    }
                }
                isLoading && items.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                items.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "No video files in this folder.",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                else -> {
                    // Playback controls bar: Repeat, Shuffle, Sort on left; Play all / Continue on right.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = onToggleRepeat,
                            modifier = Modifier.size(40.dp)
                        ) {
                            val repeatActive = repeatMode != Player.REPEAT_MODE_OFF
                            Icon(
                                imageVector = if (repeatMode == Player.REPEAT_MODE_ONE) {
                                    AppIcons.RepeatOne
                                } else {
                                    AppIcons.Repeat
                                },
                                contentDescription = when (repeatMode) {
                                    Player.REPEAT_MODE_ALL -> "Repeat all"
                                    Player.REPEAT_MODE_ONE -> "Repeat one"
                                    else -> "Repeat off"
                                },
                                tint = if (repeatActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        IconButton(
                            onClick = onToggleShuffle,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Shuffle,
                                contentDescription = if (shuffleEnabled) "Shuffle on" else "Shuffle off",
                                tint = if (shuffleEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { sortMenuExpanded = true },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = AppIcons.Sort,
                                    contentDescription = "Sort: ${sortOrder.label}",
                                    tint = if (sortOrder != VideoSortOrder.NAME) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false }
                            ) {
                                VideoSortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (order == sortOrder) "${order.label} ✓" else order.label,
                                                fontWeight = if (order == sortOrder) FontWeight.SemiBold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            sortMenuExpanded = false
                                            onSortOrderChange(order)
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        if (continueTarget != null) {
                            OutlinedButton(
                                onClick = { onPlayAll(sortedItems) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text("Play all")
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Button(
                                onClick = { onPlayVideo(continueTarget, sortedItems) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Continue")
                            }
                        } else {
                            Button(
                                onClick = { onPlayAll(sortedItems) },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Play all")
                            }
                        }
                    }

                    if (items.size >= 4 || videoQuery.isNotEmpty()) {
                        MetroFilterBar(
                            query = videoQuery,
                            placeholder = "Filter videos...",
                            onQueryChange = { videoQuery = it },
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                        )
                    }

                    HorizontalDivider()

                    if (displayedItems.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "No videos match \"$videoQuery\".",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            state = videoListState,
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            itemsIndexed(displayedItems, key = { _, item -> item.uri.toString() }) { index, item ->
                                val progress = progressMap[item.uri] ?: VideoProgress()
                                VideoRow(
                                    index = index + 1,
                                    item = item,
                                    progress = progress,
                                    isLastPlayed = item.uri == lastPlayedUri,
                                    onClick = { onPlayVideo(item, displayedItems) }
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun hasCollapsedAncestor(nodeId: String, collapsedIds: Set<String>): Boolean {
    var slash = nodeId.indexOf('/')
    while (slash > 0) {
        if (nodeId.substring(0, slash) in collapsedIds) return true
        slash = nodeId.indexOf('/', slash + 1)
    }
    return false
}

@Composable
private fun MetroFilterBar(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline)
            .padding(horizontal = 10.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Clear filter",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onQueryChange("") }
            )
        }
    }
}

@Composable
private fun OrgChartRootHeader(
    folderCount: Int,
    totalVideos: Int,
    totalDurationMs: Long,
    averageDurationMs: Long,
) {
    val lineColor = MaterialTheme.colorScheme.primary
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.primary)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(MaterialTheme.colorScheme.primary)
            )
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(
                    text = "Media Folders",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Downloads · Movies · Documents ($folderCount playable)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                FolderStatsRow(
                    videoCount = totalVideos,
                    totalDurationMs = totalDurationMs,
                    averageDurationMs = averageDurationMs
                )
            }
        }
        Canvas(
            modifier = Modifier
                .width(24.dp)
                .height(14.dp)
        ) {
            val x = 12.dp.toPx()
            drawLine(
                color = lineColor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1.5.dp.toPx()
            )
        }
    }
}

@Composable
private fun OrgChartNodeRow(
    node: FolderChartNode,
    isCollapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onSelectFolder: (ScannedFolder) -> Unit,
) {
    val playable = node.directFolder != null
    val visualDepth = node.depth.coerceAtMost(5)
    val stepWidthDp = 20.dp
    val gutterWidth = 24.dp + stepWidthDp * visualDepth
    val showChildStem = node.hasChildren && !isCollapsed

    val trunkColor = MaterialTheme.colorScheme.outline
    val branchColor = if (playable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val cardBg = if (playable) MaterialTheme.colorScheme.surface else Color(0xFF0E0E0E)
    val cardBorder = if (playable) MaterialTheme.colorScheme.outline else Color(0xFF242424)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Canvas(
            modifier = Modifier
                .width(gutterWidth)
                .fillMaxHeight()
        ) {
            val strokePx = 1.5.dp.toPx()
            val stepPx = stepWidthDp.toPx()
            val baseX = 12.dp.toPx()
            val midY = size.height / 2f

            for (d in 0 until visualDepth) {
                if (node.ancestorHasNextSibling.getOrNull(d) == true) {
                    val x = baseX + d * stepPx
                    drawLine(
                        color = trunkColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = strokePx
                    )
                }
            }

            val currentX = baseX + visualDepth * stepPx
            drawLine(
                color = trunkColor,
                start = Offset(currentX, 0f),
                end = Offset(currentX, if (node.isLastChild) midY else size.height),
                strokeWidth = strokePx
            )
            drawLine(
                color = branchColor,
                start = Offset(currentX, midY),
                end = Offset(size.width, midY),
                strokeWidth = strokePx
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 5.dp, bottom = if (showChildStem) 0.dp else 5.dp)
                    .background(cardBg)
                    .border(1.dp, cardBorder)
                    .then(
                        when {
                            node.directFolder != null -> Modifier.clickable { onSelectFolder(node.directFolder) }
                            node.hasChildren -> Modifier.clickable { onToggleCollapse() }
                            else -> Modifier
                        }
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    if (playable) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = AppIcons.FolderOpen,
                                contentDescription = null,
                                tint = if (playable) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = node.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (playable) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (playable) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (node.hasChildren) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clickable { onToggleCollapse() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isCollapsed) AppIcons.ChevronRight else AppIcons.ExpandMore,
                                        contentDescription = if (isCollapsed) "Expand subfolders" else "Collapse subfolders",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (playable) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Open folder",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        FolderStatsRow(
                            videoCount = node.videoCount,
                            totalDurationMs = node.totalDurationMs,
                            averageDurationMs = node.averageDurationMs
                        )
                    }
                }
            }
            if (showChildStem) {
                Canvas(
                    modifier = Modifier
                        .width(16.dp)
                        .height(5.dp)
                ) {
                    val x = 8.dp.toPx()
                    drawLine(
                        color = trunkColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1.5.dp.toPx()
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderStatsRow(
    videoCount: Int,
    totalDurationMs: Long,
    averageDurationMs: Long,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$videoCount video${if (videoCount == 1) "" else "s"}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary
        )
        Text(
            text = "Total ${formatChartDuration(totalDurationMs)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
        )
        Text(
            text = "Avg ${formatChartDuration(averageDurationMs)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatChartDuration(ms: Long): String =
    if (ms <= 0L) "--" else formatMs(ms)

@Composable
private fun VideoRow(
    index: Int,
    item: VideoItem,
    progress: VideoProgress,
    isLastPlayed: Boolean,
    onClick: () -> Unit
) {
    val durationMs = item.durationMs.takeIf { it > 0L } ?: progress.durationMs
    val hasResume = progress.positionMs > ResumeStore.RESUME_THRESHOLD_MS
    val progressFraction = if (hasResume && durationMs > 0L) {
        (progress.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0.02f, 1f)
    } else {
        0f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isLastPlayed) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        start = if (isLastPlayed) 13.dp else 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = 12.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = String.format(Locale.US, "%02d", index),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .widthIn(min = 36.dp)
                        .padding(end = 12.dp),
                    color = if (progress.watched) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.displayName,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (progress.watched) {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (durationMs > 0L) {
                            Text(
                                text = formatMs(durationMs),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                            )
                        }
                        Text(
                            text = item.sizeBytes.toHumanSize(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        )
                        if (hasResume) {
                            Text(
                                text = "Resume ${formatMs(progress.positionMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        if (item.subtitleUri != null) {
                            Text(
                                text = "CC",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (progress.watched) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "Watched",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        if (progressFraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.secondary)
                )
            }
        }
    }
}
