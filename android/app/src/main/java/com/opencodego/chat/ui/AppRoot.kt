package com.opencodego.chat.ui

import android.view.Window
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.opencodego.chat.data.prefs.ThemeMode
import kotlinx.coroutines.flow.collectLatest
import com.opencodego.chat.ui.screens.ChatScreen
import com.opencodego.chat.ui.screens.SettingsScreen
import com.opencodego.chat.ui.theme.OpenCodeChatTheme

@Composable
fun OpenCodeChatRoot(vm: AppViewModel, window: Window?) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val darkTheme = when (settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    if (window != null) {
        SideEffect {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    OpenCodeChatTheme(themeMode = settings.themeMode) {
        val snackbarHostState = remember { SnackbarHostState() }
        var showSettings by rememberSaveable { mutableStateOf(false) }
        val uriHandler = LocalUriHandler.current
        val saveDocumentLauncher = rememberLauncherForActivityResult(
            contract = CreateDocumentContract()
        ) { uri ->
            if (uri != null) {
                vm.savePendingDownloadToUri(uri)
            } else {
                vm.cancelPendingDownload()
            }
        }

        LaunchedEffect(vm) {
            vm.events.collectLatest { event ->
                when (event) {
                    is AppEvent.ShowSnackbar -> {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(
                            message = event.message,
                            withDismissAction = true,
                            duration = SnackbarDuration.Short
                        )
                    }

                    AppEvent.OpenSettings -> showSettings = true
                    is AppEvent.RequestSaveLocation -> {
                        runCatching {
                            saveDocumentLauncher.launch(SaveDocumentRequest(event.fileName, event.mimeType))
                        }.onFailure {
                            vm.cancelPendingDownload()
                            snackbarHostState.showSnackbar("Couldn't open the save dialog on this device.")
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (showSettings) {
                val apiKey by vm.apiKey.collectAsStateWithLifecycle()
                val connectionState by vm.connectionState.collectAsStateWithLifecycle()
                val usageState by vm.usageState.collectAsStateWithLifecycle()
                val catalog by vm.catalog.collectAsStateWithLifecycle()
                val catalogRefreshing by vm.catalogRefreshing.collectAsStateWithLifecycle()
                val catalogError by vm.catalogError.collectAsStateWithLifecycle()
                val mediaCatalog by vm.mediaCatalog.collectAsStateWithLifecycle()
                val mediaRefreshing by vm.mediaCatalogRefreshing.collectAsStateWithLifecycle()
                val mediaError by vm.mediaCatalogError.collectAsStateWithLifecycle()

                SettingsScreen(
                    apiKey = apiKey,
                    connectionState = connectionState,
                    usageState = usageState,
                    settings = settings,
                    catalog = catalog,
                    catalogRefreshing = catalogRefreshing,
                    catalogError = catalogError,
                    mediaCatalog = mediaCatalog,
                    mediaRefreshing = mediaRefreshing,
                    mediaError = mediaError,
                    onBack = { showSettings = false },
                    onSaveApiKey = { vm.saveApiKey(it) },
                    onRemoveApiKey = { vm.removeApiKey() },
                    onRefreshConnection = { vm.checkConnection(showSnackbarOnFailure = true) },
                    onRefreshCatalog = { vm.refreshCatalog() },
                    onRefreshMedia = { vm.refreshMediaCatalog() },
                    onUpdateSystemPrompt = { vm.updateSystemPrompt(it) },
                    onSetThemeMode = { vm.setThemeMode(it) },
                    onSetDefaultModel = { vm.setDefaultModel(it) },
                    onSetDefaultImageModel = { vm.selectImageModel(it) },
                    onSetSpeechSettings = { modelId, voice -> vm.setSpeechSettings(modelId, voice) },
                    onSetTranscriptionModel = { vm.setTranscriptionModel(it) },
                    onClearAllConversations = { vm.clearAllConversations() },
                    onOpenUrl = { url ->
                        runCatching { uriHandler.openUri(url) }
                            .onFailure { vm.showMessage("Couldn't open a browser for that link.") }
                    }
                )
            } else {
                ChatScreen(
                    vm = vm,
                    onOpenSettings = { showSettings = true }
                )
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(
                        start = 14.dp,
                        end = 14.dp,
                        bottom = if (showSettings) 12.dp else 96.dp
                    )
            )
        }
    }
}
