package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.files.FileDetails
import com.example.data.files.FileEntry
import com.example.ui.FilesUiState
import com.example.ui.components.MainTab
import com.example.ui.components.UltronBackground
import com.example.ui.components.UltronBottomNavBar
import com.example.ui.components.UltronCardRow
import com.example.ui.components.UltronTextField
import com.example.ui.theme.UltronCardBg
import com.example.ui.theme.UltronCrimsonBright
import com.example.ui.theme.UltronTextMuted
import com.example.ui.theme.UltronTextPrimary
import com.example.ui.theme.iosStaggeredEnter
import kotlinx.coroutines.launch

@Composable
fun FilesScreen(
    filesState: FilesUiState,
    onRefresh: () -> Unit,
    onSearchChange: (String) -> Unit,
    onOpenFolder: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onReadFile: suspend (String) -> Result<String>,
    onGetDetails: suspend (String) -> Result<FileDetails>,
    onCreate: (name: String, content: String, isFolder: Boolean) -> Unit,
    onSaveText: (path: String, content: String) -> Unit,
    onRename: (path: String, newName: String) -> Unit,
    onMove: (path: String, destFolder: String) -> Unit,
    onDelete: (path: String) -> Unit,
    onSelectTab: (MainTab) -> Unit
) {
    val scope = rememberCoroutineScope()

    var editingEntry by remember { mutableStateOf<FileEntry?>(null) }
    var editingText by remember { mutableStateOf("") }
    var renamingEntry by remember { mutableStateOf<FileEntry?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var movingEntry by remember { mutableStateOf<FileEntry?>(null) }
    var moveDestInput by remember { mutableStateOf("") }
    var detailsInfo by remember { mutableStateOf<FileDetails?>(null) }
    var actionSheetEntry by remember { mutableStateOf<FileEntry?>(null) }
    var deleteConfirmEntry by remember { mutableStateOf<FileEntry?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onRefresh()
    }

    // Text Editor Dialog
    editingEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { editingEntry = null },
            containerColor = UltronCardBg,
            title = { Text(entry.name, color = UltronTextPrimary) },
            text = {
                UltronTextField(
                    value = editingText,
                    onValueChange = { editingText = it },
                    placeholder = "File contents",
                    singleLine = false,
                    minLines = 6
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveText(entry.path, editingText)
                    editingEntry = null
                }) {
                    Text("Save", color = UltronCrimsonBright, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingEntry = null }) {
                    Text("Cancel", color = UltronTextMuted)
                }
            }
        )
    }

    // Rename Dialog
    renamingEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { renamingEntry = null },
            containerColor = UltronCardBg,
            title = { Text("Rename", color = UltronTextPrimary) },
            text = {
                UltronTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    placeholder = "New name"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (renameInput.isNotBlank()) {
                        onRename(entry.path, renameInput)
                    }
                    renamingEntry = null
                }) {
                    Text("Rename", color = UltronCrimsonBright, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingEntry = null }) {
                    Text("Cancel", color = UltronTextMuted)
                }
            }
        )
    }

    // Move Dialog
    movingEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { movingEntry = null },
            containerColor = UltronCardBg,
            title = { Text("Move ${entry.name}", color = UltronTextPrimary) },
            text = {
                UltronTextField(
                    value = moveDestInput,
                    onValueChange = { moveDestInput = it },
                    placeholder = "Destination folder path"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (moveDestInput.isNotBlank()) {
                        onMove(entry.path, moveDestInput)
                    }
                    movingEntry = null
                }) {
                    Text("Move", color = UltronCrimsonBright, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { movingEntry = null }) {
                    Text("Cancel", color = UltronTextMuted)
                }
            }
        )
    }

    // Details Dialog
    detailsInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { detailsInfo = null },
            containerColor = UltronCardBg,
            title = { Text(info.name, color = UltronTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Type: ${if (info.isDirectory) "Folder" else "File"}", color = UltronTextMuted)
                    Text("Size: ${info.sizeFormatted}", color = UltronTextMuted)
                    Text("Modified: ${info.lastModifiedFormatted}", color = UltronTextMuted)
                    Text("Path: ${info.path}", color = UltronTextMuted)
                }
            },
            confirmButton = {
                TextButton(onClick = { detailsInfo = null }) {
                    Text("Close", color = UltronCrimsonBright, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // Row Options Dialog
    actionSheetEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { actionSheetEntry = null },
            containerColor = UltronCardBg,
            title = { Text(entry.name, color = UltronTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (entry.isDirectory) {
                        TextButton(onClick = {
                            actionSheetEntry = null
                            onOpenFolder(entry.path)
                        }) { Text("Open folder", color = UltronTextPrimary) }
                    } else if (entry.isTextEditable) {
                        TextButton(onClick = {
                            actionSheetEntry = null
                            scope.launch {
                                onReadFile(entry.path).onSuccess { text ->
                                    editingText = text
                                    editingEntry = entry
                                }
                            }
                        }) { Text("Edit text", color = UltronTextPrimary) }
                    }
                    TextButton(onClick = {
                        actionSheetEntry = null
                        renameInput = entry.name
                        renamingEntry = entry
                    }) { Text("Rename", color = UltronTextPrimary) }
                    TextButton(onClick = {
                        actionSheetEntry = null
                        moveDestInput = filesState.currentPath
                        movingEntry = entry
                    }) { Text("Move", color = UltronTextPrimary) }
                    TextButton(onClick = {
                        actionSheetEntry = null
                        scope.launch {
                            onGetDetails(entry.path).onSuccess { detailsInfo = it }
                        }
                    }) { Text("Details", color = UltronTextPrimary) }
                    TextButton(onClick = {
                        actionSheetEntry = null
                        deleteConfirmEntry = entry
                    }) { Text("Delete", color = UltronCrimsonBright) }
                }
            },
            confirmButton = {
                TextButton(onClick = { actionSheetEntry = null }) {
                    Text("Close", color = UltronTextMuted)
                }
            }
        )
    }

    // Confirm Delete Dialog
    deleteConfirmEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteConfirmEntry = null },
            containerColor = UltronCardBg,
            title = { Text("Delete ${entry.name}?", color = UltronTextPrimary) },
            text = { Text("This cannot be undone.", color = UltronTextMuted) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(entry.path)
                    deleteConfirmEntry = null
                }) {
                    Text("Delete", color = UltronCrimsonBright, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmEntry = null }) {
                    Text("Cancel", color = UltronTextMuted)
                }
            }
        )
    }

    // Create File or Folder Dialog
    if (showCreateDialog) {
        var newName by remember { mutableStateOf("") }
        var newContent by remember { mutableStateOf("") }
        var isFolder by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = UltronCardBg,
            title = { Text(if (isFolder) "New folder" else "New file", color = UltronTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(onClick = { isFolder = false }) {
                            Text(
                                "Text file",
                                color = if (!isFolder) UltronCrimsonBright else UltronTextMuted
                            )
                        }
                        TextButton(onClick = { isFolder = true }) {
                            Text(
                                "Folder",
                                color = if (isFolder) UltronCrimsonBright else UltronTextMuted
                            )
                        }
                    }
                    UltronTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = if (isFolder) "Folder name" else "notes.txt"
                    )
                    if (!isFolder) {
                        UltronTextField(
                            value = newContent,
                            onValueChange = { newContent = it },
                            placeholder = "Text content (optional)",
                            singleLine = false,
                            minLines = 3
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        onCreate(newName, newContent, isFolder)
                    }
                    showCreateDialog = false
                }) {
                    Text("Create", color = UltronCrimsonBright, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel", color = UltronTextMuted)
                }
            }
        )
    }

    UltronBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .testTag("files_screen"),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (filesState.canNavigateUp) {
                            IconButton(onClick = onNavigateUp) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "Up folder",
                                    tint = UltronTextPrimary
                                )
                            }
                        }
                        Text(
                            text = "Files",
                            color = UltronTextPrimary,
                            style = MaterialTheme.typography.headlineMedium
                        )
                    }

                    IconButton(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.testTag("create_file_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Create file or folder",
                            tint = UltronCrimsonBright
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Say what to change, or tap a file.",
                    color = UltronTextMuted,
                    style = MaterialTheme.typography.bodyLarge
                )

                Spacer(modifier = Modifier.height(16.dp))

                UltronTextField(
                    value = filesState.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = "Search files",
                    testTag = "search_files_input"
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = filesState.currentPath,
                    color = UltronTextMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(12.dp))

                if (filesState.entries.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (filesState.searchQuery.isBlank()) {
                                "This folder is empty. Tap + to create a file or folder."
                            } else {
                                "No files match \"${filesState.searchQuery}\"."
                            },
                            color = UltronTextMuted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(filesState.entries, key = { _, it -> it.path }) { idx, entry ->
                            val actionLabel = when {
                                entry.isDirectory -> "Open"
                                entry.isTextEditable -> "Edit"
                                else -> "Details"
                            }
                            UltronCardRow(
                                title = entry.name,
                                actionLabel = actionLabel,
                                onRowClick = { actionSheetEntry = entry },
                                onActionClick = {
                                    when {
                                        entry.isDirectory -> onOpenFolder(entry.path)
                                        entry.isTextEditable -> {
                                            scope.launch {
                                                onReadFile(entry.path).onSuccess { text ->
                                                    editingText = text
                                                    editingEntry = entry
                                                }
                                            }
                                        }
                                        else -> {
                                            scope.launch {
                                                onGetDetails(entry.path).onSuccess { detailsInfo = it }
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.iosStaggeredEnter(idx),
                                testTag = "file_item_${entry.name}"
                            )
                        }
                    }
                }
            }

            UltronBottomNavBar(
                selectedTab = MainTab.FILES,
                onSelectTab = onSelectTab
            )
        }
    }
}
