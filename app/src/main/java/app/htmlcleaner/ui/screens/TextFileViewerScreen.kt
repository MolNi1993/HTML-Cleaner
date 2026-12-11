package app.htmlcleaner.ui.screens

import app.htmlcleaner.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

/**
 * Memory-friendly viewer for large text files (HTML sources up to 20 MB and
 * debug protocols): the file is indexed into ~6 KB segments that are read on
 * demand, so no giant string is ever built.
 */
@Composable
fun TextFileViewerScreen(files: List<Pair<String, File>>) {
    if (files.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.viewer_no_file)) }
        return
    }
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        if (files.size > 1) TabRow(selectedTabIndex = tab) {
            files.forEachIndexed { i, (label, _) -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) }) }
        }
        val file = files[tab.coerceIn(0, files.size - 1)].second
        SegmentedFileView(file)
    }
}

@Composable
private fun SegmentedFileView(file: File) {
    var offsets by remember(file) { mutableStateOf<LongArray?>(null) }
    LaunchedEffect(file) { offsets = withContext(Dispatchers.IO) { indexSegments(file) } }
    val off = offsets
    if (off == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    Text(stringResource(R.string.viewer_info, file.name, file.length(), off.size - 1), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(8.dp))
    val raf = remember(file) { RandomAccessFile(file, "r") }
    androidx.compose.runtime.DisposableEffect(file) { onDispose { runCatching { raf.close() } } }
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            items(count = off.size - 1) { i ->
                val text = remember(file, i) { readSegment(raf, off[i], off[i + 1]) }
                Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private const val SEG = 6000

private fun indexSegments(file: File): LongArray {
    val list = ArrayList<Long>()
    list.add(0)
    val len = file.length()
    RandomAccessFile(file, "r").use { raf ->
        var pos = SEG.toLong()
        val probe = ByteArray(8)
        while (pos < len) {
            raf.seek(pos)
            val n = raf.read(probe)
            var adj = 0
            // move to the start of the next UTF-8 character (skip continuation bytes 10xxxxxx)
            while (adj < n && (probe[adj].toInt() and 0xC0) == 0x80) adj++
            val p = pos + adj
            if (p >= len) break
            list.add(p)
            pos = p + SEG
        }
    }
    list.add(len)
    return list.toLongArray()
}

private fun readSegment(raf: RandomAccessFile, from: Long, to: Long): String = synchronized(raf) {
    val b = ByteArray((to - from).toInt())
    raf.seek(from); raf.readFully(b)
    String(b, Charsets.UTF_8)
}
