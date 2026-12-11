package app.htmlcleaner.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.htmlcleaner.R
import app.htmlcleaner.core.AppLanguage
import app.htmlcleaner.core.LogPolicy
import app.htmlcleaner.core.PipelineState
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** 75 s → "1:15", 3725 s → "1:02:05". */
fun formatDuration(ms: Long): String {
    val t = (ms.coerceAtLeast(0) + 500) / 1000
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Ticks once per second while [running] so that time texts stay current. */
@Composable
fun rememberNow(running: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) {
        now = System.currentTimeMillis()
        while (running) { delay(1000); now = System.currentTimeMillis() }
    }
    return now
}

/** „Vergangen 0:42 · Restzeit ca. 1:10“ while busy, „Dauer 1:52“ afterwards. */
@Composable
fun RunTimes(p: PipelineState, modifier: Modifier = Modifier) {
    if (p.startedAt == 0L) return
    val now = rememberNow(p.busy)
    val elapsed = formatDuration(p.elapsed(now))
    val text = if (p.busy) {
        val rem = p.remaining(now)
        stringResource(R.string.time_elapsed, elapsed) + " · " +
            (if (rem != null) stringResource(R.string.time_remaining, formatDuration(rem)) else stringResource(R.string.time_remaining_unknown))
    } else stringResource(R.string.time_total, elapsed)
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

@Composable
fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }
}

@Composable
fun LabeledSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onChange)
    }
}

/** Debug-protocol timing: status, instant activation, minutes after a restart, permanent. */
@Composable
fun LogPolicyControls(vm: MainViewModel) {
    val st by vm.logPolicy.collectAsState()
    val now = rememberNow(true)
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM) }
    val status = when (st.reason(now)) {
        LogPolicy.Reason.MANUAL -> stringResource(R.string.log_status_manual)
        LogPolicy.Reason.PERMANENT -> stringResource(R.string.log_status_permanent)
        LogPolicy.Reason.FIRST_INSTALL, LogPolicy.Reason.AFTER_START ->
            stringResource(R.string.log_status_until, fmt.format(Date(st.activeUntil(now) ?: now)))
        LogPolicy.Reason.INACTIVE -> stringResource(R.string.log_status_inactive)
    }
    Text(status, style = MaterialTheme.typography.bodyMedium,
        color = if (st.isActive(now)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(R.string.log_rule), style = MaterialTheme.typography.bodySmall)
    LabeledSwitch(stringResource(R.string.log_manual), st.manual) { vm.setLogManual(it) }
    LabeledSwitch(stringResource(R.string.log_permanent), st.permanent) { vm.setLogPermanent(it) }
    var text by remember(st.restartMinutes) { mutableStateOf(st.restartMinutes.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v.filter { it.isDigit() }.take(5)
            text.toIntOrNull()?.takeIf { it in 1..LogPolicy.MAX_MINUTES }?.let { vm.setLogMinutes(it) }
        },
        enabled = !st.permanent,
        singleLine = true,
        label = { Text(stringResource(R.string.log_minutes)) },
        supportingText = { Text(stringResource(R.string.log_minutes_hint, LogPolicy.MAX_MINUTES)) },
        isError = text.toIntOrNull()?.let { it !in 1..LogPolicy.MAX_MINUTES } ?: true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Language list in the settings – collapsed by default. */
@Composable
fun LanguageSection(onSelect: (String) -> Unit) {
    val ctx = LocalContext.current
    val current = remember { AppLanguage.currentLanguage(ctx) }
    var expanded by remember { mutableStateOf(false) }
    SectionCard(stringResource(R.string.set_language)) {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Translate, null)
            Spacer(Modifier.size(8.dp))
            Text(current.nativeName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                stringResource(if (expanded) R.string.collapse else R.string.expand))
        }
        if (expanded) AppLanguage.ALL.forEach { l ->
            Row(Modifier.fillMaxWidth().selectable(l.tag == current.tag) { if (l.tag != current.tag) onSelect(l.tag) },
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(l.tag == current.tag, onClick = { if (l.tag != current.tag) onSelect(l.tag) })
                Text(l.nativeName)
            }
        }
    }
}

/** First start of the GitHub edition: choose the interface language. */
@Composable
fun LanguagePickerScreen(onDone: (String) -> Unit) {
    val ctx = LocalContext.current
    var selected by remember { mutableStateOf(AppLanguage.current(ctx)) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Icon(Icons.Default.Translate, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.app_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.lang_pick_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text(stringResource(R.string.lang_pick_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        Card(Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
            Column(Modifier.padding(vertical = 6.dp)) {
                AppLanguage.ALL.forEach { l ->
                    Row(Modifier.fillMaxWidth().selectable(l.tag == selected) { selected = l.tag }.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(l.tag == selected, onClick = { selected = l.tag })
                        Text(l.nativeName, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = { onDone(selected) }, modifier = Modifier.widthIn(min = 200.dp)) { Text(stringResource(R.string.lang_pick_continue)) }
    }
}
