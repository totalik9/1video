package com.example.onebyone.ui.screen

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.onebyone.data.PlaybackSource
import com.example.onebyone.data.VideoItem
import com.example.onebyone.data.toHumanSize

/**
 * Top-level screen: shows the videos in the picked folder.
 *
 * Empty-state (no folder picked yet): prompts the user to pick one.
 * Populated-state: lists the videos, with a "Play all" header and a
 * "Change folder" button in the top bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickerScreen(
    items: List<VideoItem>,
    currentSource: PlaybackSource?,
    savedFolderName: String?,
    onPickFolder: (android.net.Uri) -> Unit,
    onChangeFolder: () -> Unit,
    onPlayIndex: (Int) -> Unit,
    onPlayAll: () -> Unit,
) {
    val pickFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) onPickFolder(uri) }

    val title = savedFolderName ?: "1video"
    val subtitle = if (currentSource == null) {
        "No folder picked yet"
    } else {
        "${items.size} video${if (items.size == 1) "" else "s"}"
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
                        IconButton(onClick = onChangeFolder) {
                            Icon(
                                Icons.Filled.Refresh,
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
                    onClick = {
                        val seed = android.provider.DocumentsContract.buildTreeDocumentUri(
                            "com.android.externalstorage.documents",
                            "primary:"
                        )
                        pickFolderLauncher.launch(seed)
                    },
                    icon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                    text = { Text("Pick folder") }
                )
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                currentSource == null -> {
                    // First-launch / cleared state.
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "No folder picked.\nTap “Pick folder” to choose one.",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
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
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "${items.size} video${if (items.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(onClick = onPlayAll) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Text("  Play all")
                        }
                    }
                    HorizontalDivider()
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        itemsIndexed(items) { index, item ->
                            VideoRow(
                                index = index + 1,
                                item = item,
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
private fun VideoRow(index: Int, item: VideoItem, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "%02d".format(index),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.size(40.dp),
            color = MaterialTheme.colorScheme.primary
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(item.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                item.sizeBytes.toHumanSize(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
        }
    }
}
