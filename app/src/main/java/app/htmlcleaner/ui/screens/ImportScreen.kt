package app.htmlcleaner.ui.screens

import app.htmlcleaner.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Preview
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.htmlcleaner.core.Stage
import app.htmlcleaner.core.PipelineState
import app.htmlcleaner.ui.RunTimes
import app.htmlcleaner.ui.ActivityActions
import app.htmlcleaner.ui.MainViewModel
import app.htmlcleaner.ui.Routes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(vm: MainViewModel, actions: ActivityActions, navigate: (String) -> Unit) {
    val url by vm.url.collectAsState()
    val urlError by vm.urlError.collectAsState()
    val pipeline by vm.pipeline.collectAsState()
    val session by vm.session.collectAsState()
    val google by vm.googleState.collectAsState()
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    fun startProcessing(manual: Boolean) {
        focus.clearFocus()
        keyboard?.hide()
        if (manual) vm.openGoogleManual() else vm.autoProcess()
    }
    var showManualSheet by remember { mutableStateOf(false) }
    var showPaste by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = url,
            onValueChange = vm::setUrl,
            label = { Text(stringResource(R.string.imp_url_label)) },
            placeholder = { Text("https://…") },
            leadingIcon = { Icon(Icons.Default.Link, null) },
            trailingIcon = {
                Row {
                    IconButton(onClick = { clipboard.getText()?.text?.let { vm.onSharedText(it) } }) { Icon(Icons.Default.ContentPaste, stringResource(R.string.paste)) }
                    if (url.isNotEmpty()) IconButton(onClick = { vm.setUrl("") }) { Icon(Icons.Default.Clear, stringResource(R.string.clear)) }
                }
            },
            isError = urlError != null,
            supportingText = { urlError?.let { Text(it) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { startProcessing(false) }),
            modifier = Modifier.fillMaxWidth(),
        )

        Button(onClick = { startProcessing(false) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Icon(Icons.Default.AutoMode, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.imp_auto))
        }
        FilledTonalButton(onClick = { startProcessing(true) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.TravelExplore, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.imp_open_google))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showManualSheet = true }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.TouchApp, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.imp_manual), maxLines = 2)
            }
            OutlinedButton(onClick = actions::pickHtmlFile, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.FileOpen, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.imp_open_file), maxLines = 2)
            }
        }
        TextButton(onClick = { confirmReset = true }, modifier = Modifier.align(Alignment.End)) {
            Icon(Icons.Default.RestartAlt, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.reset))
        }

        ProgressCard(pipeline, google.pauseMessage.takeIf { pipeline.stage == Stage.GOOGLE })

        if (session != null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val s = session!!
                    Text(stringResource(R.string.imp_current), style = MaterialTheme.typography.titleSmall)
                    s.bestTitle?.let { Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    s.originalUrl?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    if (s.rawBytes > 0) Text(stringResource(R.string.imp_html_info, s.rawBytes / 1_048_576.0, s.rawChars) + (s.googleChunks.takeIf { it > 0 }?.let { " · " + stringResource(R.string.imp_chunks, it) } ?: ""), style = MaterialTheme.typography.bodySmall)
                    if (s.imagesTotal > 0) Text(stringResource(R.string.imp_images, s.imagesOk, s.imagesTotal) + (if (s.imagesFailed > 0) " · " + stringResource(R.string.imp_images_failed, s.imagesFailed) else ""), style = MaterialTheme.typography.bodySmall)
                    if (s.processedFile != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        FilledTonalButton(onClick = { navigate(Routes.PREVIEW) }) { Icon(Icons.Default.Preview, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.nav_preview)) }
                        Button(onClick = { navigate(Routes.EXPORT) }) { Icon(Icons.Default.Download, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.export_action)) }
                    }
                    if (pipeline.stage == Stage.GOOGLE) TextButton(onClick = { navigate(Routes.PROCESSING) }) { Text(stringResource(R.string.imp_open_google_view)) }
                }
            }
        }
    }

    if (showManualSheet) {
        ModalBottomSheet(onDismissRequest = { showManualSheet = false }) {
            ListItem(headlineContent = { Text(stringResource(R.string.imp_m_google_t)) },
                supportingContent = { Text(stringResource(R.string.imp_m_google_s)) },
                leadingContent = { Icon(Icons.Default.TravelExplore, null) },
                modifier = Modifier.clickableRow { showManualSheet = false; vm.openGoogleManual() })
            ListItem(headlineContent = { Text(stringResource(R.string.imp_m_clip_t)) },
                supportingContent = { Text(stringResource(R.string.imp_m_clip_s)) },
                leadingContent = { Icon(Icons.Default.ContentPaste, null) },
                modifier = Modifier.clickableRow { showManualSheet = false; vm.importFromClipboard() })
            ListItem(headlineContent = { Text(stringResource(R.string.imp_m_paste_t)) },
                supportingContent = { Text(stringResource(R.string.imp_m_paste_s)) },
                leadingContent = { Icon(Icons.Default.TouchApp, null) },
                modifier = Modifier.clickableRow { showManualSheet = false; showPaste = true })
            ListItem(headlineContent = { Text(stringResource(R.string.imp_open_file)) },
                supportingContent = { Text(stringResource(R.string.imp_m_file_s)) },
                leadingContent = { Icon(Icons.Default.FileOpen, null) },
                modifier = Modifier.clickableRow { showManualSheet = false; actions.pickHtmlFile() })
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showPaste) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPaste = false },
            title = { Text(stringResource(R.string.imp_m_paste_t)) },
            text = {
                OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 400.dp),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp), placeholder = { Text("<!DOCTYPE html>…") })
            },
            confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { showPaste = false; vm.importHtmlText(text) }) { Text(stringResource(R.string.apply)) } },
            dismissButton = { TextButton(onClick = { showPaste = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.reset_q)) },
            text = { Text(stringResource(R.string.reset_text)) },
            confirmButton = { TextButton(onClick = { confirmReset = false; vm.reset() }) { Text(stringResource(R.string.reset)) } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun ProgressCard(p: PipelineState, pause: String?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.status.ifBlank { stringResource(R.string.stage_idle) }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("${p.progress} %", style = MaterialTheme.typography.labelLarge)
            }
            LinearProgressIndicator(progress = { p.progress / 100f }, modifier = Modifier.fillMaxWidth().height(8.dp))
            RunTimes(p)
            p.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            pause?.takeIf { it != p.detail }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary) }
            p.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            Text(stringResource(stageLabel(p.stage)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

fun stageLabel(s: Stage): Int = when (s) {
    Stage.IDLE -> R.string.stage_idle
    Stage.GOOGLE -> R.string.stage_google
    Stage.RECEIVED -> R.string.stage_received
    Stage.NORMALIZING -> R.string.stage_normalizing
    Stage.RENDERING -> R.string.stage_rendering
    Stage.RESOURCES -> R.string.stage_resources
    Stage.READY -> R.string.stage_ready
    Stage.EXPORTING -> R.string.stage_exporting
    Stage.DONE -> R.string.stage_done
    Stage.ERROR -> R.string.stage_error
}

fun Modifier.clickableRow(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
