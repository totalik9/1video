package com.example.onebyone.ui.screen

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.onebyone.data.PlaybackSource
import com.example.onebyone.data.ResumeStore
import com.example.onebyone.data.VideoItem
import com.example.onebyone.data.toHumanSize
import com.example.onebyone.ui.AppIcons
import java.util.Locale

/**
 * Top-level screen: shows the videos in the picked folder.
 *
 * Empty-state (no folder picked yet): prompts the user to pick one.
 * Populated-state: lists the videos, with a "Play all" button, a Refresh action,
 * and a "Change folder" button in the top bar.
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
    onPickFolder: () -> Unit,
    onChangeFolder: () -> Unit,
    onRefresh: () -> Unit,
    onPlayIndex: (Int) -> Unit,
    onPlayAll: () -> Unit,
) {
    val title = savedFolderName ?: "1video"
    val subtitle = when {
        currentSource == null -> "No folder picked yet"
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
                    if (currentSource != null) {
                        IconButton(onClick = onRefresh) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "Refresh folder"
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
        },
        floatingActionButton = {
            if (currentSource == null) {
                ExtendedFloatingActionButton(
                    onClick = onPickFolder,
                    icon = { Icon(AppIcons.FolderOpen, contentDescription = null) },
                    text = { Text("Pick folder") }
                )
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                currentSource == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "No folder picked.\nTap “Pick folder” to choose one.",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                permissionLost -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Text(
                                "Access to this folder was lost or the folder no longer exists.",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(onClick = onChangeFolder) {
                                Icon(AppIcons.FolderOpen, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Pick folder again")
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
