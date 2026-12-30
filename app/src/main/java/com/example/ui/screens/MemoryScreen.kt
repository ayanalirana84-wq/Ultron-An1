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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.db.MemoryFact
import com.example.ui.components.MainTab
import com.example.ui.components.UltronBackground
import com.example.ui.components.UltronBottomNavBar
import com.example.ui.components.UltronCardRow
import com.example.ui.components.UltronOutlinedButton
import com.example.ui.components.UltronTextField
import com.example.ui.theme.UltronCardBg
import com.example.ui.theme.UltronCrimsonBright
import com.example.ui.theme.UltronTextMuted
import com.example.ui.theme.UltronTextPrimary
import com.example.ui.theme.iosStaggeredEnter

@Composable
fun MemoryScreen(
    facts: List<MemoryFact>,
    onAddFact: (category: String, fact: String) -> Unit,
    onUpdateFact: (id: Long, category: String, fact: String) -> Unit,
    onDeleteFact: (id: Long) -> Unit,
    onEraseAll: () -> Unit,
    onSelectTab: (MainTab) -> Unit
) {
    var editingFact by remember { mutableStateOf<MemoryFact?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showEraseConfirm by remember { mutableStateOf(false) }

    editingFact?.let { fact ->
        var cat by remember(fact) { mutableStateOf(fact.category) }
        var body by remember(fact) { mutableStateOf(fact.fact) }

        AlertDialog(
            onDismissRequest = { editingFact = null },
            containerColor = UltronCardBg,
            title = { Text("Edit memory", color = UltronTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    UltronTextField(
                        value = cat,
                        onValueChange = { cat = it },
                        placeholder = "Category (e.g. Work)"
                    )
                    UltronTextField(
                        value = body,
                        onValueChange = { body = it },
                        placeholder = "Fact",
                        singleLine = false,
                        minLines = 2
                    )
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        onDeleteFact(fact.id)
                        editingFact = null
                    }) {
                        Text("Delete", color = UltronCrimsonBright)
                    }
                    TextButton(onClick = {
                        onUpdateFact(fact.id, cat, body)
                        editingFact = null
                    }) {
                        Text("Save", color = UltronCrimsonBright, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { editingFact = null }) {
                    Text("Cancel", color = UltronTextMuted)
                }
            }
        )
    }

    if (showAddDialog) {
        var cat by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = UltronCardBg,
            title = { Text("Add memory", color = UltronTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    UltronTextField(
                        value = cat,
                        onValueChange = { cat = it },
                        placeholder = "Category (e.g. Company, Preference)"
                    )
                    UltronTextField(
                        value = body,
                        onValueChange = { body = it },
                        placeholder = "What should Ultron remember?",
                        singleLine = false,
                        minLines = 2
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (body.isNotBlank()) {
                        onAddFact(cat.ifBlank { "Note" }, body)
                    }
                    showAddDialog = false
                }) {
                    Text("Save", color = UltronCrimsonBright, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Cancel", color = UltronTextMuted)
                }
            }
        )
    }

    if (showEraseConfirm) {
        AlertDialog(
            onDismissRequest = { showEraseConfirm = false },
            containerColor = UltronCardBg,
            title = { Text("Erase all memory?", color = UltronTextPrimary) },
            text = {
                Text(
                    "All saved facts in encrypted memory will be permanently removed.",
                    color = UltronTextMuted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onEraseAll()
                    showEraseConfirm = false
                }) {
                    Text("Erase", color = UltronCrimsonBright, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEraseConfirm = false }) {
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
                .testTag("memory_screen"),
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
                    Text(
                        text = "Memory",
                        color = UltronTextPrimary,
                        style = MaterialTheme.typography.headlineMedium
                    )
                    IconButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.testTag("add_memory_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Add memory fact",
                            tint = UltronCrimsonBright
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "What I know about you. Delete anything.",
                    color = UltronTextMuted,
                    style = MaterialTheme.typography.bodyLarge
                )

                Spacer(modifier = Modifier.height(20.dp))

                if (facts.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "No saved facts yet. Tap + or tell Ultron what to remember.",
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
                        itemsIndexed(facts, key = { _, it -> it.id }) { idx, item ->
                            UltronCardRow(
                                title = "${item.category}: ${item.fact}",
                                actionLabel = "Edit",
                                onActionClick = { editingFact = item },
                                onRowClick = { editingFact = item },
                                modifier = Modifier.iosStaggeredEnter(idx),
                                testTag = "memory_item_${item.id}"
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                UltronOutlinedButton(
                    text = "Erase all memory",
                    onClick = { showEraseConfirm = true },
                    testTag = "erase_all_memory_button"
                )
            }

            UltronBottomNavBar(
                selectedTab = MainTab.MEMORY,
                onSelectTab = onSelectTab
            )
        }
    }
}
