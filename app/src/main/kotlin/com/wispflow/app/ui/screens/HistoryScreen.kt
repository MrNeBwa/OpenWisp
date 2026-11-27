package com.wispflow.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.R
import com.wispflow.app.data.DEFAULT_CASUAL_PROFILE_ID
import com.wispflow.app.data.DEFAULT_CLEAN_ONLY_PROFILE_ID
import com.wispflow.app.data.DEFAULT_CONCISE_PROFILE_ID
import com.wispflow.app.data.DEFAULT_PERSONAL_PROFILE_ID
import com.wispflow.app.data.DEFAULT_WORK_PROFILE_ID
import com.wispflow.app.data.DictationEntry
import com.wispflow.app.ui.WispViewModel
import com.wispflow.app.ui.components.HairlineDivider
import com.wispflow.app.ui.components.MinimalBadge
import com.wispflow.app.ui.components.MinimalPrimaryButton
import com.wispflow.app.ui.components.MinimalTextField
import com.wispflow.app.ui.components.localizedModeTagRes
import com.wispflow.app.ui.theme.LocalWispPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(vm: WispViewModel) {
    val palette = LocalWispPalette.current
    val settings by vm.settings.collectAsState()
    val history = settings.history

    var searchQuery by remember { mutableStateOf("") }
    var showClearDialog by remember { mutableStateOf(false) }

    val filtered = remember(history, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            history
        } else {
            history.filter { entry ->
                entry.polishedText.contains(q, ignoreCase = true) ||
                    entry.rawText.contains(q, ignoreCase = true) ||
                    entry.profileName.contains(q, ignoreCase = true) ||
                    entry.modeTag.contains(q, ignoreCase = true)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        // Header + Clear All
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.history_title),
                fontSize = 23.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
                color = palette.textPrimary
            )
            if (history.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.history_clear_all),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showClearDialog = true }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        if (history.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            MinimalTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = stringResource(R.string.history_search_placeholder),
                singleLine = true,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.cd_search),
                        tint = palette.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_clear_search),
                                tint = palette.textTertiary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                } else {
                    null
                }
            )
        }

        Spacer(Modifier.height(10.dp))

        when {
            history.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.history_empty),
                        fontSize = 14.sp,
                        color = palette.textTertiary
                    )
                }
            }

            filtered.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.history_no_matches),
                        fontSize = 14.sp,
                        color = palette.textTertiary
                    )
                }
            }

            else -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(filtered, key = { _, e -> e.id }) { index, entry ->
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

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = palette.surface,
            title = {
                Text(
                    text = stringResource(R.string.history_clear_title),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.history_clear_message, history.size),
                    fontSize = 13.5.sp,
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                MinimalPrimaryButton(
                    text = stringResource(R.string.action_delete),
                    destructive = true,
                    onClick = {
                        vm.clearAllHistory()
                        searchQuery = ""
                        showClearDialog = false
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = palette.textSecondary
                    )
                }
            }
        )
    }
}

@Composable
private fun HistoryRow(
    entry: DictationEntry,
    onCopy: () -> Unit,
    onAddToStyle: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalWispPalette.current
    val configuration = LocalConfiguration.current
    var expanded by remember(entry.id) { mutableStateOf(false) }

    val activeLocale = remember(configuration) {
        val locales = configuration.locales
        if (locales.isEmpty) Locale.getDefault() else locales[0]
    }
    val fmt = remember(activeLocale) { SimpleDateFormat("dd MMM, HH:mm", activeLocale) }

    val localizedProfileName = when (entry.profileId) {
        DEFAULT_PERSONAL_PROFILE_ID -> stringResource(R.string.style_profile_personal_name)
        DEFAULT_CASUAL_PROFILE_ID -> stringResource(R.string.style_profile_casual_name)
        DEFAULT_WORK_PROFILE_ID -> stringResource(R.string.style_profile_work_name)
        DEFAULT_CONCISE_PROFILE_ID -> stringResource(R.string.style_profile_concise_name)
        DEFAULT_CLEAN_ONLY_PROFILE_ID -> stringResource(R.string.style_profile_clean_name)
        else -> entry.profileName
    }
    val modeLabel = localizedModeTagRes(entry.modeTag)?.let { stringResource(it) } ?: entry.modeTag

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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                MinimalBadge(text = modeLabel)
                val durationLabel = if (entry.processingMs > 0) {
                    stringResource(R.string.history_duration_sec, entry.processingMs / 1000.0)
                } else {
                    null
                }
                val meta = buildString {
                    append(localizedProfileName)
                    append(" · ")
                    append(fmt.format(Date(entry.timestampMs)))
                    if (durationLabel != null) {
                        append(" · ")
                        append(durationLabel)
                    }
                }
                Text(
                    text = meta,
                    fontSize = 11.5.sp,
                    color = palette.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(onClick = onCopy, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.cd_copy),
                        tint = palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(onClick = onAddToStyle, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = stringResource(R.string.cd_save_to_style),
                        tint = palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_delete),
                        tint = palette.textTertiary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Text(
            text = entry.polishedText,
            fontSize = 15.sp,
            color = palette.textPrimary,
            lineHeight = 22.sp
        )

        if (entry.rawText.trim() != entry.polishedText.trim()) {
            Text(
                text = stringResource(if (expanded) R.string.history_hide_raw else R.string.history_show_raw),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textTertiary,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { expanded = !expanded }
            )
            if (expanded) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Text(
                        text = entry.rawText,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}
