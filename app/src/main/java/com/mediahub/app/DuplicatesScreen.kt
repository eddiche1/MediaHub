package com.mediahub.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun DuplicatesScreen(
    state: DupState,
    actions: MediaActions,
    onScan: () -> Unit,
    onCancel: () -> Unit,
    onOpen: (List<MediaFile>, Int) -> Unit,
) {
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        HubTopBar(
            title = "الملفات المكررة",
            selectionCount = selected.size,
            onClearSelection = { selected = emptySet() },
        )

        when (state) {
            is DupState.Idle -> EmptyState(
                "👯",
                "يبحث التطبيق عن الصور والفيديوهات المتطابقة تماماً في كل الهاتف (بالحجم ثم بالبصمة الرقمية SHA-256).",
            ) {
                Button(onClick = onScan) { Text("ابدأ الفحص") }
            }

            is DupState.Scanning -> EmptyState("🔎", "جاري الفحص... قد يستغرق دقائق حسب عدد الملفات") {
                if (state.total > 0) {
                    LinearProgressIndicator(
                        progress = { state.done.toFloat() / state.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("${state.done} / ${state.total}", modifier = Modifier.padding(top = 8.dp))
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                TextButton(onClick = onCancel) { Text("إلغاء") }
            }

            is DupState.Done -> {
                val groups = state.groups
                if (groups.isEmpty()) {
                    EmptyState("✅", "لم يتم العثور على ملفات مكررة") {
                        OutlinedButton(onClick = onScan) { Text("فحص من جديد") }
                    }
                } else {
                    val wasted = groups.sumOf { g -> g.drop(1).sumOf { it.size } }
                    val allCopiesSelected = groups.any { g -> g.all { it.key in selected } }
                    val toDelete = groups.flatten().filter { it.key in selected }

                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "${groups.size} مجموعة مكررة — يمكن توفير ${formatSize(wasted)}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            "اضغط على الصورة لتحديدها، واضغط مطولاً للمعاينة. لا يتم تحديد أي شيء تلقائياً.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Groups are sorted oldest first, so "keep oldest" = select all but the first
                            OutlinedButton(onClick = {
                                selected = groups.flatMap { g -> g.drop(1).map { it.key } }.toSet()
                            }) { Text("اقتراح: احتفظ بالأقدم") }
                            Button(
                                enabled = selected.isNotEmpty(),
                                onClick = {
                                    if (allCopiesSelected) {
                                        confirm = true
                                    } else {
                                        actions.trash(toDelete) { ok -> if (ok) selected = emptySet() }
                                    }
                                },
                            ) { Text("حذف المحدد (${selected.size})") }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(groups, key = { g -> g.first().key }) { group ->
                            Card(Modifier.padding(horizontal = 8.dp)) {
                                Column(Modifier.padding(8.dp)) {
                                    Text(
                                        "${group.size} نسخ · ${formatSize(group.first().size)} للنسخة",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(group, key = { f -> f.key }) { f ->
                                            Column(Modifier.width(120.dp)) {
                                                ThumbCell(
                                                    item = f,
                                                    selected = f.key in selected,
                                                    selecting = true,
                                                    showMeta = false,
                                                    onClick = { selected = selected.toggled(f.key) },
                                                    onLongClick = { onOpen(group, group.indexOf(f)) },
                                                )
                                                Text(
                                                    f.folder.trimEnd('/').ifEmpty { "—" },
                                                    fontSize = 11.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(fullDate(f.dateMillis), fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirm) {
        val toDelete = (state as? DupState.Done)?.groups.orEmpty().flatten().filter { it.key in selected }
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("تحذير") },
            text = { Text("حددت كل النسخ في مجموعة واحدة على الأقل، وسيُحذف هذا الملف بالكامل من هاتفك (إلى سلة المهملات). هل تريد المتابعة؟") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    actions.trash(toDelete) { ok -> if (ok) selected = emptySet() }
                }) { Text("متابعة") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("إلغاء") } },
        )
    }
}
