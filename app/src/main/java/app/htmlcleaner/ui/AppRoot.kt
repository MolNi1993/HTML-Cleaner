package app.htmlcleaner.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Preview
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.htmlcleaner.R
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import app.htmlcleaner.ui.screens.DebugScreen
import app.htmlcleaner.ui.screens.ExportScreen
import app.htmlcleaner.ui.screens.HistoryScreen
import app.htmlcleaner.ui.screens.ImportScreen
import app.htmlcleaner.ui.screens.PreviewScreen
import app.htmlcleaner.ui.screens.ProcessingScreen
import app.htmlcleaner.ui.screens.SettingsScreen
import app.htmlcleaner.ui.screens.TextFileViewerScreen

object Routes {
    const val IMPORT = "import"
    const val PROCESSING = "processing"
    const val PREVIEW = "preview"
    const val EXPORT = "export"
    const val HISTORY = "history"
    const val DEBUG = "debug"
    const val SETTINGS = "settings"
    const val VIEWER = "viewer"
}

private data class Dest(val route: String, val label: Int, val icon: ImageVector)

private val DESTS = listOf(
    Dest(Routes.IMPORT, R.string.nav_import, Icons.Default.Language),
    Dest(Routes.PROCESSING, R.string.nav_processing, Icons.Default.TravelExplore),
    Dest(Routes.PREVIEW, R.string.nav_preview, Icons.Default.Preview),
    Dest(Routes.EXPORT, R.string.nav_export, Icons.Default.Download),
    Dest(Routes.HISTORY, R.string.nav_history, Icons.Default.History),
    Dest(Routes.DEBUG, R.string.nav_debug, Icons.Default.BugReport),
    Dest(Routes.SETTINGS, R.string.nav_settings, Icons.Default.Settings),
)

/** What the text viewer should show (set before navigating to [Routes.VIEWER]). */
object ViewerTarget {
    @Volatile var title: String = ""
    @Volatile var files: List<Pair<String, java.io.File>> = emptyList()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: MainViewModel, activityActions: ActivityActions) {
    val nav = rememberNavController()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route
    val fullscreen by vm.fullscreen.collectAsState()
    val pipeline by vm.pipeline.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.events.collect { ev ->
            when (ev) {
                is UiEvent.Navigate -> nav.go(ev.route)
                is UiEvent.Snackbar -> snackbar.showSnackbar(ev.message)
                is UiEvent.AskInputFolder -> activityActions.askInputFolder(ev.initialUri)
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = current != Routes.PROCESSING && current != Routes.PREVIEW,
        drawerContent = {
            ModalDrawerSheet {
                Text(stringResource(R.string.app_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(24.dp, 20.dp))
                HorizontalDivider()
                DESTS.forEach { d ->
                    NavigationDrawerItem(
                        label = { Text(stringResource(d.label)) },
                        icon = { Icon(d.icon, null) },
                        selected = current == d.route,
                        onClick = { scope.launch { drawer.close() }; nav.go(d.route) },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.reset)) },
                    icon = { Icon(Icons.Default.RestartAlt, null) },
                    selected = false,
                    onClick = { scope.launch { drawer.close() }; confirmReset = true },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.exit)) },
                    icon = { Icon(Icons.Default.PowerSettingsNew, null) },
                    selected = false,
                    onClick = { scope.launch { drawer.close() }; confirmExit = true },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }
        },
    ) {
        Scaffold(
            topBar = {
                if (!fullscreen) Column {
                    TopAppBar(
                        title = {
                            val d = DESTS.firstOrNull { it.route == current }
                            Text(if (d != null) stringResource(d.label) else if (current == Routes.VIEWER) ViewerTarget.title else stringResource(R.string.app_title),
                                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        },
                        navigationIcon = { IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, stringResource(R.string.menu)) } },
                        actions = {
                            IconButton(onClick = { confirmReset = true }) { Icon(Icons.Default.RestartAlt, stringResource(R.string.reset)) }
                            IconButton(onClick = { confirmExit = true }) { Icon(Icons.Default.PowerSettingsNew, stringResource(R.string.exit)) }
                        },
                    )
                    if (pipeline.busy && current != Routes.IMPORT && current != Routes.PROCESSING) {
                        LinearProgressIndicator(progress = { pipeline.progress / 100f }, modifier = Modifier.fillMaxWidth())
                        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
                            Text("${pipeline.progress} %", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 8.dp))
                            RunTimes(pipeline)
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(if (fullscreen) androidx.compose.foundation.layout.PaddingValues(0.dp) else pad)) {
                NavHost(nav, startDestination = Routes.IMPORT) {
                    composable(Routes.IMPORT) { ImportScreen(vm, activityActions) { nav.go(it) } }
                    composable(Routes.PROCESSING) { ProcessingScreen(vm) { nav.go(it) } }
                    composable(Routes.PREVIEW) { PreviewScreen(vm) { nav.go(it) } }
                    composable(Routes.EXPORT) { ExportScreen(vm, activityActions) }
                    composable(Routes.HISTORY) { HistoryScreen(vm) }
                    composable(Routes.DEBUG) { DebugScreen(vm, activityActions) { nav.go(it) } }
                    composable(Routes.SETTINGS) { SettingsScreen(vm, activityActions) }
                    composable(Routes.VIEWER) { TextFileViewerScreen(ViewerTarget.files) }
                }
            }
        }
    }
    ConfirmDialogs(confirmReset, confirmExit, pipeline.busy,
        onDismissReset = { confirmReset = false }, onReset = { confirmReset = false; vm.reset() },
        onDismissExit = { confirmExit = false }, onExit = { confirmExit = false; activityActions.exitApp() })
}

@Composable
private fun ConfirmDialogs(
    confirmReset: Boolean, confirmExit: Boolean, busy: Boolean,
    onDismissReset: () -> Unit, onReset: () -> Unit, onDismissExit: () -> Unit, onExit: () -> Unit,
) {
    if (confirmReset) AlertDialog(
        onDismissRequest = onDismissReset,
        title = { Text(stringResource(R.string.reset_q)) },
        text = { Text(stringResource(R.string.reset_text)) },
        confirmButton = { TextButton(onClick = onReset) { Text(stringResource(R.string.reset)) } },
        dismissButton = { TextButton(onClick = onDismissReset) { Text(stringResource(R.string.cancel)) } },
    )
    if (confirmExit) AlertDialog(
        onDismissRequest = onDismissExit,
        title = { Text(stringResource(R.string.exit_q)) },
        text = { Text(stringResource(if (busy) R.string.exit_text_busy else R.string.exit_text)) },
        confirmButton = { TextButton(onClick = onExit) { Text(stringResource(R.string.exit)) } },
        dismissButton = { TextButton(onClick = onDismissExit) { Text(stringResource(R.string.cancel)) } },
    )
}

fun NavHostController.go(route: String) {
    if (currentDestination?.route == route) return
    navigate(route) {
        popUpTo(Routes.IMPORT) { saveState = route != Routes.VIEWER }
        launchSingleTop = true
        restoreState = route != Routes.VIEWER
    }
}

/** Things only the Activity can do (pickers, sharing). */
interface ActivityActions {
    fun pickHtmlFile()
    fun pickOutputFolder()
    fun pickInputFolder()
    fun askInputFolder(initial: android.net.Uri?)
    fun exportLog(file: java.io.File)
    fun shareFile(file: java.io.File, mime: String)
    fun openUri(uri: android.net.Uri, mime: String)
    fun changeLanguage(tag: String)
    fun exitApp()
}

