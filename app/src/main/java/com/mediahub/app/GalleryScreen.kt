package com.mediahub.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun GalleryScreen(
    items: List<MediaFile>,
    access: Access,
    actions: MediaActions,
    onOpen: (List<MediaFile>, Int) -> Unit,
    onRequestAccess: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var filter by remember { mutableIntStateOf(0) } // 0 = all, 1 = photos, 2 = videos
    var selected by remember { mutableStateOf(setOf<String>()) }

    val filtered = remember(items, filter) {
        when (filter) {
            1 -> items.filter { !it.isVideo }
            2 -> items.filter { it.isVideo }
            else -> items
        }
    }
    // Items are already sorted newest first, so groupBy keeps the day order.
    val groups = remember(filtered) { filtered.groupBy { dayHeader(it.dateMillis) }.toList() }
    val selectedItems = remember(selected, items) { items.filter { it.key in selected } }

    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }

    Column(Modifier.fillMaxSize()) {
        HubTopBar(
            title = "المعرض (${filtered.size})",
            selectionCount = selected.size,
            onClearSelection = { selected = emptySet() },
            selectionActions = {
                IconButton(onClick = {
                    actions.moveToPrivate(selectedItems) { ok -> if (ok) selected = emptySet() }
                }) { Icon(Icons.Default.Lock, contentDescription = "نقل إلى القسم الخاص") }
                IconButton(onClick = {
                    actions.trash(selectedItems) { ok -> if (ok) selected = emptySet() }
                }) { Icon(Icons.Default.Delete, contentDescription = "حذف") }
            },
        )

        TabRow(selectedTabIndex = filter) {
            listOf("الكل", "صور", "فيديوهات").forEachIndexed { i, title ->
                Tab(selected = filter == i, onClick = { filter = i }, text = { Text(title) })
            }
        }

        if (access == Access.PARTIAL) {
            PartialBanner(onAll = onRequestAccess, onSettings = onOpenSettings)
        }

        if (filtered.isEmpty()) {
            EmptyState("🖼️", "لا توجد ملفات لعرضها")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
            ) {
                groups.forEach { (day, list) ->
                    item(key = "h_$day", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "$day · ${list.size}",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { selected = selected + list.map { it.key } }) {
                                Text("تحديد اليوم")
                            }
                        }
                    }
                    items(list, key = { it.key }) { f ->
                        ThumbCell(
                            item = f,
                            selected = f.key in selected,
                            selecting = selected.isNotEmpty(),
                            onClick = {
                                if (selected.isNotEmpty()) {
                                    selected = selected.toggled(f.key)
                                } else {
                                    onOpen(filtered, filtered.indexOfFirst { it.key == f.key })
                                }
                            },
                            onLongClick = { selected = selected.toggled(f.key) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PartialBanner(onAll: () -> Unit, onSettings: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "سمحت للتطبيق برؤية صور وفيديوهات محددة فقط، لذلك لن تظهر بقية الملفات. " +
                    "للحصول على معرض كامل اسمح بالوصول إلى كل الصور والفيديوهات.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row {
                TextButton(onClick = onAll) { Text("السماح بالكل") }
                TextButton(onClick = onSettings) { Text("الإعدادات") }
            }
        }
    }
}
