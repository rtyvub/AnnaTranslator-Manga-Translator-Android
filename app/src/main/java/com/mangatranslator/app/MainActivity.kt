package com.mangatranslator.app

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.mangatranslator.app.domain.model.AppThemeMode
import com.mangatranslator.app.ui.reader.ReaderScreen
import com.mangatranslator.app.ui.reader.ReaderViewModel
import com.mangatranslator.app.ui.theme.MangaTranslatorTheme

class MainActivity : ComponentActivity() {

    private val viewModel: ReaderViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        requestOptimalRefreshRate()
        com.mangatranslator.app.webview.AdBlocker.initialize(applicationContext)

        handleIncomingIntent(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsState()
            val isDarkTheme = when (uiState.config.appThemeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            LaunchedEffect(isDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
            }
            MangaTranslatorTheme(darkTheme = isDarkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ReaderScreen(viewModel = viewModel)
                }
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestOptimalRefreshRate()
    }

    private fun requestOptimalRefreshRate() {
        runCatching {
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            }
            if (activeDisplay != null) {
                val activeMode = activeDisplay.mode
                val bestMode = activeDisplay.supportedModes
                    .filter {
                        it.physicalWidth == activeMode.physicalWidth &&
                            it.physicalHeight == activeMode.physicalHeight
                    }
                    .maxByOrNull { it.refreshRate }
                val params = window.attributes
                var changed = false
                if (bestMode != null && bestMode.modeId != params.preferredDisplayModeId) {
                    params.preferredDisplayModeId = bestMode.modeId
                    changed = true
                }
                val targetHz = bestMode?.refreshRate ?: activeDisplay.refreshRate
                if (targetHz > 60f && params.preferredRefreshRate != targetHz) {
                    params.preferredRefreshRate = targetHz
                    changed = true
                }
                if (changed) {
                    window.attributes = params
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                window.decorView.requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action != Intent.ACTION_SEND) return

        val mime = intent.type.orEmpty()
        if (mime.startsWith("image/")) {
            val sharedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (sharedUri != null) {
                viewModel.loadLocalOrSharedImage(sharedUri, "Shared Comic Image")
                return
            }
        }

        if (mime == "application/pdf" || mime.contains("zip") || mime.contains("cbz")) {
            val sharedDocUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (sharedDocUri != null) {
                viewModel.openDocumentUri(sharedDocUri)
                return
            }
        }

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!sharedText.isNullOrBlank()) {
            val extractedUrl = Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(sharedText)?.value
            if (extractedUrl != null && com.mangatranslator.app.webview.AdBlocker.isSafeHttpWebUrl(extractedUrl)) {
                viewModel.loadUrl(extractedUrl)
                return
            }
            if (sharedText.contains("file://", ignoreCase = true) ||
                sharedText.contains("javascript:", ignoreCase = true)
            ) {
                viewModel.loadUrl(sharedText.trim())
            }
        }

        if (intent.action == Intent.ACTION_VIEW) {
            val viewUriStr = intent.dataString?.trim()
            if (!viewUriStr.isNullOrBlank()) {
                viewModel.loadUrl(viewUriStr)
            }
        }
    }
}
