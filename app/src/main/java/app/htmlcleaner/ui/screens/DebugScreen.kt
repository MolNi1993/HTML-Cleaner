package app.htmlcleaner.ui.screens

import app.htmlcleaner.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.htmlcleaner.ui.ActivityActions
import app.htmlcleaner.ui.MainViewModel
import app.htmlcleaner.ui.Routes
import app.htmlcleaner.ui.ViewerTarget
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DebugScreen(vm: MainViewModel, actions: ActivityActions, navigate: (String) -> Unit) {
    var refresh by remember { mutableIntStateOf(0) }
    var showAll by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val logs = remember(refresh) { vm.logs() }
    val session by vm.session.collectAsState()
    val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.MEDIUM) }
    val msgNoLog = stringResource(R.string.dbg_no_log)
    val msgDeleted = stringResource(R.string.dbg_deleted)

    fun open(f: java.io.File) {
        ViewerTarget.title = f.name
        ViewerTarget.files = listOf(f.name to f)
        navigate(Routes.VIEWER)
    }

    Column(Modifier.fillMaxSize().then(if (showAll) Modifier else Modifier.verticalScroll(rememberScrollState())).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.dbg_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.dbg_intro), style = MaterialTheme.typography.bodySmall)
        androidx.compose.material3.Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { app.htmlcleaner.ui.LogPolicyControls(vm) }
        }
        FilledTonalButton(onClick = { vm.latestLog()?.let(::open) ?: vm.snackbar(msgNoLog) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Description, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.dbg_open_last))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.latestLog()?.let(actions::exportLog) ?: vm.snackbar(msgNoLog) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.SaveAlt, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.dbg_export))
            }
            OutlinedButton(onClick = { vm.latestLog()?.let { actions.shareFile(it, "text/plain") } ?: vm.snackbar(msgNoLog) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Share, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.dbg_share))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showAll = !showAll; refresh++ }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.List, null); Spacer(Modifier.size(6.dp)); Text(stringResource(if (showAll) R.string.dbg_hide_list else R.string.dbg_show_all))
            }
            OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Delete, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.dbg_delete))
            }
        }
        val s = session
        if (s?.rawFile != null) {
            TextButton(onClick = {
                ViewerTarget.title = "HTML"
                ViewerTarget.files = listOfNotNull("rawGoogleHtml (Original)" to s.rawFile, s.processedFile?.let { "processedHtml" to it })
                navigate(Routes.VIEWER)
            }) { Text(stringResource(R.string.dbg_view_html)) }
            Text("SHA-256: ${s.rawSha256 ?: "–"}", style = MaterialTheme.typography.labelSmall)
        }
        HorizontalDivider()
        if (showAll) LazyColumn(Modifier.weight(1f)) {
            items(logs, key = { it.absolutePath }) { f ->
                ListItem(
                    headlineContent = { Text(f.name) },
                    supportingContent = { Text("${fmt.format(Date(f.lastModified()))} · " + stringResource(R.string.bytes, f.length())) },
                    trailingContent = { androidx.compose.material3.IconButton(onClick = { actions.shareFile(f, "text/plain") }) { Icon(Icons.Default.Share, stringResource(R.string.share)) } },
                    modifier = Modifier.clickable { open(f) },
                )
            }
        } else Text(stringResource(R.string.dbg_count, logs.size), style = MaterialTheme.typography.bodySmall)
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.dbg_delete_q)) },
        text = { Text(stringResource(R.string.dbg_delete_text)) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; val n = vm.deleteLogs(); vm.snackbar(String.format(msgDeleted, n)); refresh++ }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
