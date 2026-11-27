package com.wispflow.app.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.ui.theme.WispColors

private data class NavTab(val label: String, val icon: ImageVector)

@Composable
fun WispAppRoot(
    vm: WispViewModel,
    onRequestMicPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onPickCustomStt: () -> Unit,
    onPickCustomLlm: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        vm.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val tabs = remember {
        listOf(
            NavTab("Главная", Icons.Rounded.Home),
            NavTab("Стиль", Icons.Rounded.Tune),
            NavTab("Модели", Icons.Rounded.Memory),
            NavTab("История", Icons.Rounded.History)
        )
    }

    Scaffold(
        containerColor = WispColors.Bg,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = WispColors.SurfaceElevated,
                    contentColor = WispColors.TextPrimary
                )
            }
        },
        bottomBar = {
            Column {
                HairlineDivider()
                NavigationBar(
                    containerColor = WispColors.NavBar,
                    contentColor = WispColors.TextPrimary,
                    tonalElevation = 0.dp
                ) {
                    tabs.forEachIndexed { index, tab ->
                        val selected = selectedTab == index
                        NavigationBarItem(
                            selected = selected,
                            onClick = { selectedTab = index },
                            icon = {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    modifier = Modifier.size(21.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = WispColors.Primary,
                                selectedTextColor = WispColors.Primary,
                                indicatorColor = Color.Transparent,
                                unselectedIconColor = WispColors.TextTertiary,
                                unselectedTextColor = WispColors.TextTertiary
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
                0 -> HomeScreen(
                    vm = vm,
                    onRequestMicPermission = onRequestMicPermission,
                    onRequestOverlayPermission = onRequestOverlayPermission,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onNavigateToModels = { selectedTab = 2 }
                )

                1 -> StyleScreen(vm = vm)

                2 -> ModelsScreen(
                    vm = vm,
                    onPickCustomStt = onPickCustomStt,
                    onPickCustomLlm = onPickCustomLlm
                )

                3 -> HistoryScreen(vm = vm)
            }
        }
    }
}
