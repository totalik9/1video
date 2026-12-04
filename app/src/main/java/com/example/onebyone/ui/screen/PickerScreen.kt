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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.onebyone.data.FolderChartNode
import com.example.onebyone.data.PlaybackSource
import com.example.onebyone.data.ResumeStore
import com.example.onebyone.data.ScannedFolder
import com.example.onebyone.data.VideoItem
import com.example.onebyone.data.buildFolderOrgChart
import com.example.onebyone.data.toHumanSize
import com.example.onebyone.ui.AppIcons
import java.util.Locale

/**
 * Top-level screen:
 *   - Initial start (no folder selected yet): lets the user scan Downloads,
 *     Movies, and Documents for playable video folders, or pick any folder
 *     manually via SAF.
 *   - Organizational flow chart: displays discovered playable folders in a
 *     connected tree hierarchy with video count, total duration, and average
 *     duration per folder.
 *   - Active folder: lists videos with resume badges, Play all, Refresh,
 *     Scan media folders, and manual folder picker actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickerScreen(
    items: List<VideoItem>,
    resumePositions: Map<Uri, Long>,
    currentSource: PlaybackSource?,
    savedFolderName: String?,
    isLoading: Boolean,
    permissionLost: Boolean,
    showingScanView: Boolean,
    isScanning: Boolean,
    hasScanned: Boolean,
    scanPermissionDenied: Boolean,
    scannedFolders: List<ScannedFolder>,
    onOpenScanView: () -> Unit,
    onScanFolders: () -> Unit,
    onSelectScannedFolder: (ScannedFolder) -> Unit,
    onPickFolder: () -> Unit,
    onChangeFolder: () -> Unit,
    onRefresh: () -> Unit,
    onPlayIndex: (Int) -> Unit,
    onPlayAll: () -> Unit,
) {
    val inScanMode = currentSource == null || showingScanView
    val chartNodes = remember(scannedFolders) { buildFolderOrgChart(scannedFolders) }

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
        else -> "${items.size} video${if (items.size == 1) "" else "s"}"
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
                    // Initial start screen: scan media folders or pick manually.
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
                    val totalVideos = scannedFolders.sumOf { it.videoCount }
                    val totalDurationMs = scannedFolders.sumOf { it.totalDurationMs }
                    val avgDurationMs = if (totalVideos > 0) totalDurationMs / totalVideos else 0L

                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp)
                    ) {
                        item(key = "org_chart_root") {
                            OrgChartRootHeader(
                                folderCount = scannedFolders.size,
                                totalVideos = totalVideos,
                                totalDurationMs = totalDurationMs,
                                averageDurationMs = avgDurationMs
                            )
                        }
                        items(chartNodes, key = { it.id }) { node ->
                            OrgChartNodeRow(
                                node = node,
                                onSelectFolder = onSelectScannedFolder
                            )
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(onClick = onPlayAll) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Play all")
                        }
                    }
                    HorizontalDivider()
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        itemsIndexed(items, key = { _, item -> item.uri.toString() }) { index, item ->
                            VideoRow(
                                index = index + 1,
                                item = item,
                                resumeMs = resumePositions[item.uri] ?: 0L,
                                onClick = { onPlayIndex(index) }
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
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
        // Trunk stem connecting root card down into top-level folders (Downloads, Movies, Documents).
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
    onSelectFolder: (ScannedFolder) -> Unit,
) {
    val playable = node.directFolder != null
    val visualDepth = node.depth.coerceAtMost(5)
    val stepWidthDp = 20.dp
    val gutterWidth = 24.dp + stepWidthDp * visualDepth

    val trunkColor = MaterialTheme.colorScheme.outline
    val branchColor = if (playable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val cardBg = if (playable) MaterialTheme.colorScheme.surface else Color(0xFF0E0E0E)
    val cardBorder = if (playable) MaterialTheme.colorScheme.outline else Color(0xFF242424)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        // Organizational flow chart connectors (vertical trunks + elbow branch into node box).
        Canvas(
            modifier = Modifier
                .width(gutterWidth)
                .fillMaxHeight()
        ) {
            val strokePx = 1.5.dp.toPx()
            val stepPx = stepWidthDp.toPx()
            val baseX = 12.dp.toPx()
            val midY = size.height / 2f

            // Ancestor vertical trunks for sibling branches continuing below.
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

            // Current node's vertical + horizontal elbow into the card.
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

        // Folder node card (+ seamless downward stem when this folder has subfolders).
        Column(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 5.dp, bottom = if (node.hasChildren) 0.dp else 5.dp)
                    .background(cardBg)
                    .border(1.dp, cardBorder)
                    .then(
                        if (node.directFolder != null) {
                            Modifier.clickable { onSelectFolder(node.directFolder) }
                        } else {
                            Modifier
                        }
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    // Solid Metro accent bar marks directly playable folder nodes.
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
                            if (playable) {
                                Spacer(modifier = Modifier.width(6.dp))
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
            if (node.hasChildren) {
                // Connects flush from this folder card down into its child branches.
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
    resumeMs: Long,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = String.format(Locale.US, "%02d", index),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .widthIn(min = 36.dp)
                .padding(end = 12.dp),
            color = MaterialTheme.colorScheme.primary
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(item.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    item.sizeBytes.toHumanSize(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
                if (resumeMs > ResumeStore.RESUME_THRESHOLD_MS) {
                    Text(
                        "Resume ${formatMs(resumeMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }
    }
}
