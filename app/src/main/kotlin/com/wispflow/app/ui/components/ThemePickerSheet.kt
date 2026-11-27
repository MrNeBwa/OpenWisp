package com.wispflow.app.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.R
import com.wispflow.app.data.AppThemeId
import com.wispflow.app.ui.theme.LocalWispPalette
import com.wispflow.app.ui.theme.OpenWispPalettes
import com.wispflow.app.ui.theme.WispPalette

private data class ThemeOptionMeta(
    val id: AppThemeId,
    @StringRes val nameRes: Int,
    @StringRes val descRes: Int
)

private val AllThemeOptions = listOf(
    ThemeOptionMeta(AppThemeId.OBSIDIAN, R.string.theme_obsidian, R.string.theme_obsidian_desc),
    ThemeOptionMeta(AppThemeId.PAPER, R.string.theme_paper, R.string.theme_paper_desc),
    ThemeOptionMeta(AppThemeId.COBALT, R.string.theme_cobalt, R.string.theme_cobalt_desc),
    ThemeOptionMeta(AppThemeId.SAGE, R.string.theme_sage, R.string.theme_sage_desc),
    ThemeOptionMeta(AppThemeId.AMBER, R.string.theme_amber, R.string.theme_amber_desc),
    ThemeOptionMeta(AppThemeId.DYNAMIC, R.string.theme_dynamic, R.string.theme_dynamic_desc)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemePickerSheet(
    selectedTheme: AppThemeId,
    onSelectTheme: (AppThemeId) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalWispPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.textPrimary,
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = palette.borderStrong)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = stringResource(R.string.theme_picker_title),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.3).sp,
                    color = palette.textPrimary
                )
                Text(
                    text = stringResource(R.string.theme_picker_sub),
                    fontSize = 12.5.sp,
                    color = palette.textSecondary
                )
            }

            AllThemeOptions.chunked(2).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { meta ->
                        ThemeSwatchCard(
                            meta = meta,
                            selected = meta.id == selectedTheme,
                            onClick = { onSelectTheme(meta.id) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (rowItems.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeSwatchCard(
    meta: ThemeOptionMeta,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activePalette = LocalWispPalette.current
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val preview: WispPalette = remember(meta.id, configuration) {
        OpenWispPalettes.resolve(meta.id, context)
    }

    val borderColor = if (selected) activePalette.primary else activePalette.border
    val borderWidth = if (selected) 1.5.dp else 1.dp

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        color = activePalette.surfaceElevated,
        border = BorderStroke(borderWidth, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            // Live miniature UI preview swatch
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(preview.bg)
                    .border(1.dp, preview.border, RoundedCornerShape(9.dp))
                    .padding(8.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(preview.textPrimary.copy(alpha = 0.85f))
                        )
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(preview.accent)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(14.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(preview.surface)
                                .border(0.75.dp, preview.border, RoundedCornerShape(6.dp))
                        )
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .height(14.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(preview.primary)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(meta.nameRes),
                        fontSize = 13.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = activePalette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(meta.descRes),
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = activePalette.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (selected) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(activePalette.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.cd_active),
                            tint = activePalette.onPrimary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
    }
}
