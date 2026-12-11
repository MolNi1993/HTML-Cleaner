package app.htmlcleaner.ui.screens

import app.htmlcleaner.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.htmlcleaner.core.PdfOrientation
import app.htmlcleaner.core.SdocxMode
import app.htmlcleaner.export.ExportManager
import app.htmlcleaner.export.ExportManager.Format
import app.htmlcleaner.ui.ActivityActions
import app.htmlcleaner.ui.MainViewModel

@Composable
fun ExportScreen(vm: MainViewModel, actions: ActivityActions) {
    val s by vm.settings.collectAsState()
    val st by vm.exportState.collectAsState()
    val session by vm.session.collectAsState()
    val pipeline by vm.pipeline.collectAsState()
    var txt by remember { mutableStateOf(s.exportTxt) }
    var pdf by remember { mutableStateOf(s.exportPdf) }
    var sdocx by remember { mutableStateOf(s.exportSdocx) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        session?.bestTitle?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        Card {
            Column(Modifier.padding(12.dp)) {
                Text(stringResource(R.string.exp_formats), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
                CheckRow(stringResource(R.string.exp_txt), txt) { txt = it }
                CheckRow(stringResource(R.string.exp_pdf), pdf) { pdf = it }
                CheckRow(stringResource(R.string.exp_sdocx), sdocx) { sdocx = it }
            }
        }

        if (pdf) Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.exp_pdf_settings), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(PdfOrientation.PORTRAIT to stringResource(R.string.exp_portrait), PdfOrientation.LANDSCAPE to stringResource(R.string.exp_landscape), PdfOrientation.AUTO to stringResource(R.string.exp_auto)).forEach { (o, l) ->
                        FilterChip(selected = s.pdfOrientation == o, onClick = { vm.updateSettings { it.copy(pdfOrientation = o) } }, label = { Text(l) })
                    }
                }
                Text(stringResource(R.string.exp_margins, s.pdfMarginMm), style = MaterialTheme.typography.bodyMedium)
                Slider(value = s.pdfMarginMm.toFloat(), onValueChange = { v -> vm.updateSettings { it.copy(pdfMarginMm = v.toInt()) } }, valueRange = 0f..30f, steps = 29)
                Text(stringResource(R.string.exp_scale, s.pdfScalePercent), style = MaterialTheme.typography.bodyMedium)
                Slider(value = s.pdfScalePercent.toFloat(), onValueChange = { v -> vm.updateSettings { it.copy(pdfScalePercent = (v / 5).toInt() * 5) } }, valueRange = 50f..150f)
                SwitchRow(stringResource(R.string.exp_header), s.pdfHeader) { v -> vm.updateSettings { it.copy(pdfHeader = v) } }
                SwitchRow(stringResource(R.string.exp_show_url), s.pdfShowUrl) { v -> vm.updateSettings { it.copy(pdfShowUrl = v) } }
                SwitchRow(stringResource(R.string.exp_show_date), s.pdfShowDate) { v -> vm.updateSettings { it.copy(pdfShowDate = v) } }
            }
        }
        if (sdocx) Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.exp_sdocx_title), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = s.sdocxMode == SdocxMode.TEXT_AND_IMAGES, onClick = { vm.updateSettings { it.copy(sdocxMode = SdocxMode.TEXT_AND_IMAGES) } }, label = { Text(stringResource(R.string.exp_sdocx_text)) })
                    FilterChip(selected = s.sdocxMode == SdocxMode.PAGE_IMAGES, onClick = { vm.updateSettings { it.copy(sdocxMode = SdocxMode.PAGE_IMAGES) } }, label = { Text(stringResource(R.string.exp_sdocx_pages)) })
                }
                Text(stringResource(if (s.sdocxMode == SdocxMode.TEXT_AND_IMAGES) R.string.exp_sdocx_text_hint else R.string.exp_sdocx_pages_hint),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        if (txt) Card {
            Column(Modifier.padding(12.dp)) {
                Text("TXT", style = MaterialTheme.typography.titleSmall)
                SwitchRow(stringResource(R.string.exp_txt_header), s.txtIncludeHeader) { v -> vm.updateSettings { it.copy(txtIncludeHeader = v) } }
                SwitchRow(stringResource(R.string.exp_txt_alt), s.txtIncludeImageAlt) { v -> vm.updateSettings { it.copy(txtIncludeImageAlt = v) } }
            }
        }

        Card {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Folder, null)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.exp_output_folder), style = MaterialTheme.typography.labelMedium)
                    Text(st.targetLabel ?: vm.outputTargetDescription(), style = MaterialTheme.typography.bodyMedium)
                }
                TextButton(onClick = actions::pickOutputFolder) { Text(stringResource(R.string.change)) }
            }
        }

        val formats = buildSet { if (txt) add(Format.TXT); if (pdf) add(Format.PDF); if (sdocx) add(Format.SDOCX) }
        Button(onClick = { vm.startExport(formats) }, enabled = !st.running && session?.processedFile != null && formats.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.exp_start))
        }
        if (session?.processedFile == null) Text(stringResource(R.string.exp_no_html), color = MaterialTheme.colorScheme.error)

        if (st.items.isNotEmpty()) Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.exp_progress), style = MaterialTheme.typography.titleSmall)
                if (pipeline.stage == app.htmlcleaner.core.Stage.EXPORTING || pipeline.startProgress == 80) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.LinearProgressIndicator(progress = { ((pipeline.progress - 80) / 20f).coerceIn(0f, 1f) }, modifier = Modifier.weight(1f))
                        Text("  ${((pipeline.progress - 80) * 5).coerceIn(0, 100)} %", style = MaterialTheme.typography.labelLarge)
                    }
                    app.htmlcleaner.ui.RunTimes(pipeline)
                }
                st.items.forEach { (f, item) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(70.dp))
                        when (item.status) {
                            ExportManager.ItemStatus.WAITING -> { Icon(Icons.Default.HourglassEmpty, null, Modifier.size(18.dp)); Text(" " + stringResource(R.string.exp_waiting)) }
                            ExportManager.ItemStatus.RUNNING -> { CircularProgressIndicator(progress = { item.percent / 100f }, modifier = Modifier.size(18.dp), strokeWidth = 2.dp); Text("  ${item.percent} %") }
                            ExportManager.ItemStatus.DONE -> { Icon(Icons.Default.CheckCircle, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary); Text(" ✓") }
                            ExportManager.ItemStatus.FAILED -> { Icon(Icons.Default.Error, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error); Text(" " + stringResource(R.string.error)) }
                            ExportManager.ItemStatus.SKIPPED -> Text(stringResource(R.string.exp_skipped))
                        }
                    }
                    item.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (item.status == ExportManager.ItemStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
                    item.savedAs?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                HorizontalDivider()
                st.summary?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                st.hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
                if (st.running) OutlinedButton(onClick = vm::cancelExport) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

@Composable
fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked, onChange); Text(label)
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onChange)
    }
}
