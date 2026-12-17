package com.mangatranslator.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.mangatranslator.app.core.NetworkResult
import com.mangatranslator.app.domain.model.ApiProvider
import com.mangatranslator.app.domain.model.TranslationConfig
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApiKeySetupDialog(
    initialConfig: TranslationConfig,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onSave: (TranslationConfig) -> Unit,
    onTestConnection: suspend (TranslationConfig) -> NetworkResult<String>
) {
    val context = LocalContext.current
    var selectedProvider by remember { mutableStateOf(initialConfig.provider) }
    var apiKeysMap by remember {
        mutableStateOf(
            ApiProvider.entries.associateWith { p -> initialConfig.keyFor(p) }
        )
    }
    var apiKey by remember { mutableStateOf(apiKeysMap[selectedProvider].orEmpty()) }
    var modelName by remember { mutableStateOf(initialConfig.modelName) }
    var isKeyVisible by remember { mutableStateOf(false) }

    var isMatureUncensored by remember { mutableStateOf(initialConfig.isMatureUncensored) }
    var preserveHonorifics by remember { mutableStateOf(initialConfig.preserveHonorifics) }
    var storyContextHint by remember { mutableStateOf(initialConfig.storyContextHint) }

    var testStatus by remember { mutableStateOf<NetworkResult<String>?>(null) }
    var isTesting by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "AI Provider Setup",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )

                Text(
                    text = "Paste an API key below or open Settings to configure Gemini, DeepSeek, DeepL, Sarvam, or a Self-Hosted GPU backend.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                )

                Text(
                    text = "1. Select AI Provider",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ApiProvider.entries.forEach { provider ->
                        FilterChip(
                            selected = selectedProvider == provider,
                            onClick = {
                                apiKeysMap = apiKeysMap + (selectedProvider to apiKey.trim())
                                selectedProvider = provider
                                apiKey = apiKeysMap[provider].orEmpty()
                                modelName = provider.defaultModel()
                                testStatus = null
                            },
                            label = {
                                val savedSuffix = if (apiKeysMap[provider].orEmpty().isNotBlank()) " ✓" else ""
                                Text(
                                    text = (if (provider.hasFreeTier) "${provider.displayName} (Free)" else provider.displayName) + savedSuffix,
                                    fontSize = 11.sp
                                )
                            }
                        )
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = selectedProvider.tierSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(selectedProvider.portalUrl)))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(selectedProvider.getKeyButtonLabel)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "2. ${selectedProvider.keyFieldLabel} ($modelName)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = {
                        val trimmed = it.trim()
                        apiKey = trimmed
                        apiKeysMap = apiKeysMap + (selectedProvider to trimmed)
                        testStatus = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    placeholder = { Text("Paste your API key here") },
                    singleLine = true,
                    visualTransformation = if (isKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { isKeyVisible = !isKeyVisible }) {
                            Icon(
                                if (isKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle visibility"
                            )
                        }
                    }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            isTesting = true
                            testStatus = null
                            coroutineScope.launch {
                                testStatus = onTestConnection(
                                    initialConfig.copy(
                                        provider = selectedProvider,
                                        apiKey = apiKey,
                                        modelName = modelName
                                    )
                                )
                                isTesting = false
                            }
                        },
                        enabled = apiKey.isNotBlank() && !isTesting
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Testing…")
                        } else {
                            Text("Test Connection")
                        }
                    }
                }

                testStatus?.let { status ->
                    Spacer(Modifier.height(8.dp))
                    when (status) {
                        is NetworkResult.Success -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(8.dp))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text(status.data, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        is NetworkResult.Error -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(8.dp))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(8.dp))
                                Text(status.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                        is NetworkResult.Loading -> {}
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Faithful Direct Dialogue", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("Preserve raw idioms and strong dialogue tone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = isMatureUncensored, onCheckedChange = { isMatureUncensored = it })
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Authentic Scanlation Honorifics", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("Keep -san, -kun, oppa, hyung", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = preserveHonorifics, onCheckedChange = { preserveHonorifics = it })
                }

                OutlinedTextField(
                    value = storyContextHint,
                    onValueChange = { storyContextHint = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    label = { Text("Story Context Hint (Optional)") },
                    singleLine = true
                )

                Spacer(Modifier.height(16.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(onClick = onOpenSettings) {
                        Text("Open Settings")
                    }
                    Row(horizontalArrangement = Arrangement.End) {
                        if (apiKey.isNotBlank()) {
                            TextButton(onClick = { apiKey = ""; testStatus = null }) {
                                Text("Clear", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Cancel")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val finalKeys = apiKeysMap + (selectedProvider to apiKey.trim())
                                onSave(
                                    initialConfig.copy(
                                        provider = selectedProvider,
                                        apiKey = apiKey.trim(),
                                        apiKeys = finalKeys,
                                        modelName = modelName,
                                        isMatureUncensored = isMatureUncensored,
                                        preserveHonorifics = preserveHonorifics,
                                        storyContextHint = storyContextHint
                                    )
                                )
                                onDismiss()
                            },
                            enabled = apiKey.isNotBlank()
                        ) {
                            Text("Save & Apply")
                        }
                    }
                }
            }
        }
    }
}
