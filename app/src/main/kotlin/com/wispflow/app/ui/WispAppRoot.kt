package com.wispflow.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.MainActivity
import com.wispflow.app.R
import com.wispflow.app.ui.components.HairlineDivider
import com.wispflow.app.ui.screens.HistoryScreen
import com.wispflow.app.ui.screens.HomeScreen
import com.wispflow.app.ui.screens.ModelsScreen
import com.wispflow.app.ui.screens.StyleScreen
import com.wispflow.app.ui.theme.LocalWispPalette

private data class NavTab(@StringRes val labelRes: Int, val icon: ImageVector)

@Composable
fun WispAppRoot(
    vm: WispViewModel,
    pendingTab: Int?,
    onConsumePendingTab: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onPickCustomStt: () -> Unit,
    onPickCustomLlm: () -> Unit,
    onChangeAppLocale: (String) -> Unit
) {
    val palette = LocalWispPalette.current
    var selectedTab by rememberSaveable { mutableIntStateOf(MainActivity.TAB_HOME) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(pendingTab) {
        if (pendingTab != null) {
            selectedTab = pendingTab.coerceIn(MainActivity.TAB_HOME, MainActivity.TAB_HISTORY)
            onConsumePendingTab()
        }
    }

    LaunchedEffect(Unit) {
        vm.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val tabs = remember {
        listOf(
            NavTab(R.string.nav_home, Icons.Rounded.Home),
            NavTab(R.string.nav_style, Icons.Rounded.Tune),
            NavTab(R.string.nav_models, Icons.Rounded.Memory),
            NavTab(R.string.nav_history, Icons.Rounded.History)
        )
    }

    Scaffold(
        containerColor = palette.bg,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = palette.surfaceElevated,
                    contentColor = palette.textPrimary
                )
            }
        },
        bottomBar = {
            Column {
                HairlineDivider()
                NavigationBar(
                    containerColor = palette.navBar,
                    contentColor = palette.textPrimary,
                    tonalElevation = 0.dp
                ) {
                    tabs.forEachIndexed { index, tab ->
                        val selected = selectedTab == index
                        val label = stringResource(tab.labelRes)
                        NavigationBarItem(
                            selected = selected,
                            onClick = { selectedTab = index },
                            icon = {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = label,
                                    modifier = Modifier.size(21.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = palette.primary,
                                selectedTextColor = palette.primary,
                                indicatorColor = Color.Transparent,
                                unselectedIconColor = palette.textTertiary,
                                unselectedTextColor = palette.textTertiary
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                MainActivity.TAB_HOME -> HomeScreen(
                    vm = vm,
                    onRequestMicPermission = onRequestMicPermission,
                    onRequestOverlayPermission = onRequestOverlayPermission,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onNavigateToModels = { selectedTab = MainActivity.TAB_MODELS },
                    onNavigateToStyle = { selectedTab = MainActivity.TAB_STYLE }
                )

                MainActivity.TAB_STYLE -> StyleScreen(
                    vm = vm,
                    onRequestMicPermission = onRequestMicPermission
                )

                MainActivity.TAB_MODELS -> ModelsScreen(
                    vm = vm,
                    onPickCustomStt = onPickCustomStt,
                    onPickCustomLlm = onPickCustomLlm,
                    onChangeAppLocale = onChangeAppLocale
                )

                MainActivity.TAB_HISTORY -> HistoryScreen(vm = vm)
            }
        }
    }
}
