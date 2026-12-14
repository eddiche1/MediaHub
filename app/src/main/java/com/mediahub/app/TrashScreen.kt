package com.mediahub.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun TrashScreen(
    items: List<MediaFile>,
    actions: MediaActions,
    onOpen: (List<MediaFile>, Int) -> Unit,
) {
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    val selectedItems = remember(selected, items) { items.filter { it.key in selected } }

    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }

    Column(Modifier.fillMaxSize()) {
        HubTopBar(
            title = "سلة المهملات (${items.size})",
            selectionCount = selected.size,
            onClearSelection = { selected = emptySet() },
            selectionActions = {
                TextButton(onClick = {
                    actions.restore(selectedItems) { ok -> if (ok) selected = emptySet() }
                }) { Text("استعادة") }
                TextButton(onClick = { confirm = true }) { Text("حذف نهائي") }
            },
            actions = {
                if (items.isNotEmpty()) {
                    TextButton(onClick = { selected = items.map { it.key }.toSet() }) {
                        Text("تحديد الكل")
                    }
                }
            },
        )

        Text(
            "تبقى الملفات هنا نحو 30 يوماً ثم يحذفها النظام تلقائياً.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        if (items.isEmpty()) {
            EmptyState("🗑️", "سلة المهملات فارغة")
        } else {
            FlatMediaGrid(
                items = items,
                selected = selected,
                onClick = { index ->
                    if (selected.isNotEmpty()) selected = selected.toggled(items[index].key)
                    else onOpen(items, index)
                },
                onLongClick = { f -> selected = selected.toggled(f.key) },
            )
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("حذف نهائي؟") },
            text = { Text("سيتم حذف ${selectedItems.size} ملف نهائياً من الهاتف، ولا يمكن التراجع عن ذلك.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    actions.deleteForever(selectedItems) { ok -> if (ok) selected = emptySet() }
                }) { Text("حذف") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("إلغاء") } },
        )
    }
}
