package app.htmlcleaner.ui.screens

import app.htmlcleaner.R
import androidx.compose.ui.res.stringResource
import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Javascript
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.htmlcleaner.core.HtmlChunkTransfer
import app.htmlcleaner.google.JsResult
import app.htmlcleaner.google.evalJs
import app.htmlcleaner.render.HtmlRenderer
import app.htmlcleaner.ui.MainViewModel
import app.htmlcleaner.ui.Routes
import app.htmlcleaner.ui.ViewerTarget
import java.io.File

/** „Gerenderte Seite“ – the complete HTML rendered as a real web page. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewScreen(vm: MainViewModel, navigate: (String) -> Unit) {
    val session by vm.session.collectAsState()
    val settings by vm.settings.collectAsState()
    val fullscreen by vm.fullscreen.collectAsState()
    val pipeline by vm.pipeline.collectAsState()
    val ctx = LocalContext.current
    val renderer = remember { HtmlRenderer(vm.container.log, vm.container.images) }
    var loading by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var info by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var startedAt by remember { mutableStateOf(0L) }
    var stats by remember { mutableStateOf<HtmlRenderer.Stats?>(null) }
    var renderMs by remember { mutableStateOf(0L) }

    val webView = remember {
        WebView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) { progress = newProgress }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            vm.registerDomSnapshot(null)
            vm.setFullscreen(false)
            webView.stopLoading(); webView.destroy()
        }
    }

    BackHandler(enabled = fullscreen) { vm.setFullscreen(false) }

    val processed = session?.processedFile
    LaunchedEffect(processed, settings.javaScriptEnabled, settings.blockTrackers, reloadKey) {
        if (processed == null) return@LaunchedEffect
        loading = true; info = null
        renderer.configure(webView, settings.javaScriptEnabled, settings.blockTrackers, openLinksExternally = true,
            onPageStarted = { startedAt = System.currentTimeMillis() },
            onPageFinished = { title ->
                loading = false
                val ms = System.currentTimeMillis() - startedAt
                vm.onRendered(title, ms)
                stats = renderer.stats(); renderMs = ms
                info = "ok"
            })
        val html = withContext(Dispatchers.IO) { processed.readText(Charsets.UTF_8) }
        renderer.load(webView, html, session!!.baseUrl)
        if (settings.javaScriptEnabled) {
            vm.registerDomSnapshot {
                // live DOM after scripts ran – chunked like the Google transfer
                val len = JsResult.string(webView.evalJs("(function(){window.__hxDom=document.documentElement.outerHTML;return String(window.__hxDom.length)})()"))?.toIntOrNull() ?: return@registerDomSnapshot null
                val n = 256 * 1024
                val chunks = maxOf(1, (len + n - 1) / n)
                val f = File(ctx.cacheDir, "work/dom_snapshot.html")
                f.parentFile?.mkdirs()
                val t = HtmlChunkTransfer(f, len, chunks)
                for (i in 0 until chunks) {
                    val c = JsResult.string(webView.evalJs("window.__hxDom.substring(${i * n}, ${minOf(len, (i + 1) * n)})", 30_000)) ?: run { t.close(); return@registerDomSnapshot null }
                    t.append(i, c)
                }
                webView.evalJs("window.__hxDom=null")
                val r = t.finish(null)
                if (r.lengthOk) f else null
            }
        } else vm.registerDomSnapshot(null)
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (!fullscreen) {
                Surface(tonalElevation = 2.dp) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { navigate(Routes.IMPORT) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                        IconButton(onClick = { reloadKey++ }) { Icon(Icons.Default.Refresh, stringResource(R.string.reload)) }
                        IconButton(onClick = { vm.setFullscreen(true) }) { Icon(Icons.Default.Fullscreen, stringResource(R.string.fullscreen)) }
                        FilterChip(selected = settings.javaScriptEnabled, onClick = vm::toggleJavaScript,
                            label = { Text(stringResource(if (settings.javaScriptEnabled) R.string.js_on else R.string.js_off)) }, leadingIcon = { Icon(Icons.Default.Javascript, null) })
                        IconButton(onClick = { navigate(Routes.EXPORT) }) { Icon(Icons.Default.Download, stringResource(R.string.export_action)) }
                        IconButton(onClick = {
                            val s = session
                            ViewerTarget.title = "HTML"
                            ViewerTarget.files = listOfNotNull(s?.processedFile?.let { "processedHtml" to it }, s?.rawFile?.let { "rawGoogleHtml (Original)" to it })
                            navigate(Routes.VIEWER)
                        }) { Icon(Icons.Default.Code, stringResource(R.string.show_html)) }
                        IconButton(onClick = { navigate(Routes.DEBUG) }) { Icon(Icons.Default.BugReport, stringResource(R.string.nav_debug)) }
                    }
                }
                if (loading) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
            if (processed == null) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    if (pipeline.busy) CircularProgressIndicator()
                    else Text(stringResource(R.string.prev_empty), style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                AndroidView(factory = { (webView.parent as? ViewGroup)?.removeView(webView); webView }, modifier = Modifier.weight(1f).fillMaxWidth())
                if (!fullscreen) info?.let {
                    Surface(tonalElevation = 1.dp) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                            stats?.let { st -> Text(stringResource(R.string.prev_stats, renderMs, st.requests, st.blocked, st.fromCache, st.failed) + " · " + stringResource(if (settings.javaScriptEnabled) R.string.js_on else R.string.js_off), style = MaterialTheme.typography.labelSmall) }
                            if (!settings.javaScriptEnabled) TextButton(onClick = vm::toggleJavaScript, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                Text(stringResource(R.string.prev_retry_js), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
        if (fullscreen) {
            SmallFloatingActionButton(onClick = { vm.setFullscreen(false) }, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                Icon(Icons.Default.FullscreenExit, stringResource(R.string.fullscreen_exit))
            }
        }
    }
}
