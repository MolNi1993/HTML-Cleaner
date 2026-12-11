package app.htmlcleaner.ui.screens

import app.htmlcleaner.R
import androidx.compose.ui.res.stringResource
import android.view.ViewGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.htmlcleaner.core.Stage
import app.htmlcleaner.ui.MainViewModel
import app.htmlcleaner.ui.Routes

/**
 * The Google Rich Results WebView (foreground, as required for the DOM
 * interaction) plus a permanently visible control bar.
 */
@Composable
fun ProcessingScreen(vm: MainViewModel, navigate: (String) -> Unit) {
    val g by vm.googleState.collectAsState()
    val pipeline by vm.pipeline.collectAsState()
    val controller = vm.container.googleController
    val loading by controller.loadingProgress.collectAsState()
    val currentUrl by controller.currentUrl.collectAsState()
    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus(); keyboard?.hide() }

    DisposableEffect(Unit) {
        controller.attachActivity(ctx)
        onDispose { controller.detachActivity(ctx) }
    }

    Column(Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text((if (pipeline.stage == Stage.GOOGLE) (g.message.ifBlank { pipeline.status }) else pipeline.status).ifBlank { stringResource(R.string.stage_idle) },
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${pipeline.progress} %", style = MaterialTheme.typography.labelLarge)
                }
                LinearProgressIndicator(progress = { pipeline.progress / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp))
                app.htmlcleaner.ui.RunTimes(pipeline)
                g.subProgress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().height(3.dp)) }
                if (loading in 1..99) Text(stringResource(R.string.proc_page_loading, loading), style = MaterialTheme.typography.labelSmall)
                Text(currentUrl.take(90), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                g.pauseMessage?.let { Text(it, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                if (g.paused != null) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = vm::retryGoogle) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.size(4.dp)); Text(stringResource(R.string.retry)) }
                        OutlinedButton(onClick = vm::continueManually) { Icon(Icons.Default.PanTool, null); Spacer(Modifier.size(4.dp)); Text(stringResource(R.string.proc_manual)) }
                        OutlinedButton(onClick = vm::extractNow) { Text(stringResource(R.string.proc_extract_short)) }
                        TextButton(onClick = { vm.cancelGoogle(); navigate(Routes.IMPORT) }) { Icon(Icons.Default.Close, null); Text(stringResource(R.string.cancel)) }
                    }
                }
                if (pipeline.stage != Stage.GOOGLE && pipeline.stage != Stage.IDLE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { navigate(Routes.PREVIEW) }) { Text(stringResource(R.string.proc_to_preview)) }
                        OutlinedButton(onClick = { navigate(Routes.IMPORT) }) { Text(stringResource(R.string.proc_to_import)) }
                    }
                }
            }
        }

        AndroidView(
            factory = {
                val wv = controller.webView()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onRelease = { v -> (v.parent as? ViewGroup)?.removeView(v) },
        )

        Surface(tonalElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = vm::extractNow, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Download, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.proc_extract), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClick = vm::importFromClipboard) { Icon(Icons.Default.ContentPaste, stringResource(R.string.imp_m_clip_t)) }
            }
        }
    }
}
