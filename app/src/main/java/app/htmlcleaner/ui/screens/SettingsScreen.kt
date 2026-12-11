package app.htmlcleaner.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.htmlcleaner.BuildConfig
import app.htmlcleaner.R
import app.htmlcleaner.core.ThemeMode
import app.htmlcleaner.ui.ActivityActions
import app.htmlcleaner.ui.LanguageSection
import app.htmlcleaner.ui.LogPolicyControls
import app.htmlcleaner.ui.MainViewModel
import app.htmlcleaner.ui.SectionCard

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: MainViewModel, actions: ActivityActions) {
    val s by vm.settings.collectAsState()
    var confirmAll by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LanguageSection(onSelect = actions::changeLanguage)
        SectionCard(stringResource(R.string.set_appearance)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(ThemeMode.SYSTEM to R.string.set_theme_system, ThemeMode.LIGHT to R.string.set_theme_light, ThemeMode.DARK to R.string.set_theme_dark).forEach { (m, l) ->
                    FilterChip(selected = s.theme == m, onClick = { vm.updateSettings { it.copy(theme = m) } }, label = { Text(stringResource(l)) })
                }
            }
        }
        SectionCard(stringResource(R.string.set_output)) {
            Text(vm.folderLabel(s.outputTreeUri) ?: stringResource(R.string.set_output_none), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = actions::pickOutputFolder) { Text(stringResource(R.string.choose_folder)) }
                if (s.outputTreeUri != null) TextButton(onClick = vm::clearOutputFolder) { Text(stringResource(R.string.remove)) }
            }
            vm.folderLabel(s.lastExplicitOutputTreeUri)?.takeIf { s.outputTreeUri == null }?.let {
                Text(stringResource(R.string.set_output_last, it), style = MaterialTheme.typography.bodySmall)
            }
        }
        SectionCard(stringResource(R.string.set_input)) {
            Text(vm.folderLabel(s.inputTreeUri) ?: stringResource(R.string.not_set), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.set_input_hint), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = actions::pickInputFolder) { Text(stringResource(R.string.choose_folder)) }
                if (s.inputTreeUri != null) TextButton(onClick = vm::clearInputFolder) { Text(stringResource(R.string.remove)) }
            }
        }
        SectionCard(stringResource(R.string.set_render)) {
            Text(stringResource(R.string.set_js), style = MaterialTheme.typography.labelLarge)
            RadioRow(stringResource(R.string.set_js_off), !s.javaScriptEnabled) { vm.updateSettings { it.copy(javaScriptEnabled = false) } }
            RadioRow(stringResource(R.string.set_js_on), s.javaScriptEnabled) { vm.updateSettings { it.copy(javaScriptEnabled = true) } }
            SwitchRow(stringResource(R.string.set_block), s.blockTrackers) { v -> vm.updateSettings { it.copy(blockTrackers = v) } }
            SwitchRow(stringResource(R.string.set_lazy), s.fixLazyImages) { v -> vm.updateSettings { it.copy(fixLazyImages = v) } }
            SwitchRow(stringResource(R.string.set_relative), s.resolveRelativeUrls) { v -> vm.updateSettings { it.copy(resolveRelativeUrls = v) } }
        }
        SectionCard(stringResource(R.string.set_google)) {
            Text(stringResource(R.string.set_google_lang), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("auto" to stringResource(R.string.set_google_lang_device), "de" to "Deutsch", "en" to "English").forEach { (k, l) ->
                    FilterChip(selected = s.googleLanguage == k, onClick = { vm.updateSettings { it.copy(googleLanguage = k) } }, label = { Text(l) })
                }
            }
            Text(stringResource(R.string.set_chunk), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(128, 256, 512).forEach { k -> FilterChip(selected = s.chunkSizeKiB == k, onClick = { vm.updateSettings { it.copy(chunkSizeKiB = k) } }, label = { Text("$k KiB") }) }
            }
            Text(stringResource(R.string.set_timeout), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(120, 180, 300).forEach { k -> FilterChip(selected = s.googleTimeoutSec == k, onClick = { vm.updateSettings { it.copy(googleTimeoutSec = k) } }, label = { Text("$k s") }) }
            }
        }
        SectionCard(stringResource(R.string.set_export_history)) {
            SwitchRow(stringResource(R.string.set_auto_export), s.autoExportAfterProcessing) { v -> vm.updateSettings { it.copy(autoExportAfterProcessing = v) } }
            SwitchRow(stringResource(R.string.set_keep_html), s.keepHtmlAfterExport) { v -> vm.updateSettings { it.copy(keepHtmlAfterExport = v) } }
        }
        SectionCard(stringResource(R.string.log_section)) { LogPolicyControls(vm) }
        SectionCard(stringResource(R.string.reset)) {
            Text(stringResource(R.string.set_reset_all_hint), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { confirmAll = true }) { Text(stringResource(R.string.set_reset_all)) }
        }
        Text("${stringResource(R.string.app_name)} · ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
    if (confirmAll) AlertDialog(
        onDismissRequest = { confirmAll = false },
        title = { Text(stringResource(R.string.set_reset_all_q)) },
        text = { Text(stringResource(R.string.set_reset_all_text)) },
        confirmButton = { TextButton(onClick = { confirmAll = false; vm.resetEverything() }) { Text(stringResource(R.string.reset)) } },
        dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick); Text(label)
    }
}
