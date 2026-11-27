package com.wispflow.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import com.wispflow.app.data.LocaleHelper
import com.wispflow.app.data.ModelKind
import com.wispflow.app.ui.WispAppRoot
import com.wispflow.app.ui.WispViewModel
import com.wispflow.app.ui.theme.LocalWispPalette
import com.wispflow.app.ui.theme.OpenWispPalettes
import com.wispflow.app.ui.theme.OpenWispTheme

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_TAB = "com.wispflow.app.extra.OPEN_TAB"
        const val TAB_HOME = 0
        const val TAB_STYLE = 1
        const val TAB_MODELS = 2
        const val TAB_HISTORY = 3
    }

    private val vm: WispViewModel by viewModels()
    private val pendingTab = mutableStateOf<Int?>(null)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        vm.refreshPermissions()
    }

    private val sttPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importCustomModel(uri, ModelKind.STT)
        }
    }

    private val llmPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importCustomModel(uri, ModelKind.LLM)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapBaseContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleTabIntent(intent)

        val initialDark = OpenWispPalettes.resolve(vm.settings.value.appTheme, this).isDark
        applyEdgeToEdge(isDark = initialDark)

        setContent {
            val settings by vm.settings.collectAsState()
            OpenWispTheme(themeId = settings.appTheme) {
                val palette = LocalWispPalette.current
                LaunchedEffect(palette.isDark) {
                    applyEdgeToEdge(isDark = palette.isDark)
                }

                WispAppRoot(
                    vm = vm,
                    pendingTab = pendingTab.value,
                    onConsumePendingTab = { pendingTab.value = null },
                    onRequestMicPermission = { requestAudioAndNotificationPermissions() },
                    onRequestOverlayPermission = { openOverlayPermissionSettings() },
                    onOpenAccessibilitySettings = { openAccessibilitySettings() },
                    onPickCustomStt = { sttPicker.launch(arrayOf("*/*")) },
                    onPickCustomLlm = { llmPicker.launch(arrayOf("*/*")) },
                    onChangeAppLocale = { code ->
                        val shouldRecreate = LocaleHelper.applyAppLocale(this, code)
                        vm.updateAppLocale(code)
                        if (shouldRecreate) {
                            recreate()
                        }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTabIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.refreshPermissions()
        vm.syncSystemLocaleIfNeeded()
    }

    private fun handleTabIntent(intent: Intent?) {
        if (intent == null || !intent.hasExtra(EXTRA_OPEN_TAB)) return
        val tab = intent.getIntExtra(EXTRA_OPEN_TAB, -1)
        if (tab in TAB_HOME..TAB_HISTORY) {
            pendingTab.value = tab
            intent.removeExtra(EXTRA_OPEN_TAB)
        }
    }

    private fun applyEdgeToEdge(isDark: Boolean) {
        val style = if (isDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = style,
            navigationBarStyle = style
        )
    }

    private fun requestAudioAndNotificationPermissions() {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        startActivity(intent)
    }
}
