package com.wispflow.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.data.DictationEntry
import com.wispflow.app.ui.theme.WispColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(vm: WispViewModel) {
    val settings by vm.settings.collectAsState()
    val history = settings.history

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Text(
            text = "История",
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp,
            color = WispColors.TextPrimary
        )

        Spacer(Modifier.height(14.dp))

        if (history.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Записей пока нет",
                    fontSize = 14.sp,
                    color = WispColors.TextTertiary
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                itemsIndexed(history, key = { _, e -> e.id }) { index, entry ->
                    if (index > 0) HairlineDivider()
                    HistoryRow(
                        entry = entry,
                        onCopy = { vm.copyText(entry.polishedText) },
                        onAddToStyle = { vm.addSampleToStyle(entry.polishedText) },
                        onDelete = { vm.deleteHistoryEntry(entry.id) }
                    )
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    entry: DictationEntry,
    onCopy: () -> Unit,
    onAddToStyle: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember(entry.id) { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("dd MMM, HH:mm", Locale("ru")) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val meta = buildString {
                append(entry.profileName)
                append(" · ")
                append(fmt.format(Date(entry.timestampMs)))
                if (entry.processingMs > 0) {
                    append(" · ")
                    append(String.format("%.1f с", entry.processingMs / 1000.0))
                }
            }
            Text(
                text = meta,
                fontSize = 11.5.sp,
                color = WispColors.TextTertiary
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(onClick = onCopy, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Rounded.ContentCopy,
                        contentDescription = "Копировать",
                        tint = WispColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(onClick = onAddToStyle, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Rounded.BookmarkAdd,
                        contentDescription = "В образцы",
                        tint = WispColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Удалить",
                        tint = WispColors.TextTertiary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Text(
            text = entry.polishedText,
            fontSize = 15.sp,
            color = WispColors.TextPrimary,
            lineHeight = 22.sp
        )

        if (entry.rawText.trim() != entry.polishedText.trim()) {
            Text(
                text = if (expanded) "Скрыть исходник" else "Исходник",
                fontSize = 12.sp,
                color = WispColors.TextTertiary,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { expanded = !expanded }
            )
            if (expanded) {
                Text(
                    text = entry.rawText,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = WispColors.TextSecondary
                )
            }
        }
    }
}
