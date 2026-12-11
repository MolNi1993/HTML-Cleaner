package app.htmlcleaner

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import app.htmlcleaner.core.AppLanguage
import app.htmlcleaner.core.Str
import app.htmlcleaner.service.ExportForegroundService
import app.htmlcleaner.ui.LanguagePickerScreen
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.htmlcleaner.ui.ActivityActions
import app.htmlcleaner.ui.AppRoot
import app.htmlcleaner.ui.MainViewModel
import app.htmlcleaner.ui.theme.HtmlCleanerTheme
import java.io.File

class MainActivity : ComponentActivity(), ActivityActions {

    private val vm: MainViewModel by viewModels()
    private var pendingLog: File? = null

    private val openHtml = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.openHtmlFile(it) }
    }
    private val pickOutput = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { vm.onOutputFolderChosen(it) }
    }
    private val pickInput = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { vm.onInputFolderGranted(it) }
    }
    private val createLog = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val f = pendingLog
        if (uri != null && f != null) vm.exportLogTo(uri, f)
        pendingLog = null
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        var showPicker by mutableStateOf(AppLanguage.needsPicker(this))
        setContent {
            val settings by vm.settings.collectAsState()
            HtmlCleanerTheme(settings.theme) {
                if (showPicker) {
                    Surface(Modifier.fillMaxSize()) {
                        LanguagePickerScreen { tag ->
                            val changed = tag != AppLanguage.current(this)
                            AppLanguage.set(this, tag)
                            vm.container.log.i("App", "Sprache beim ersten Start gewählt: $tag")
                            if (changed) applyLanguage() else showPicker = false
                        }
                    }
                } else AppRoot(vm, this)
            }
        }
        if (savedInstanceState == null) handleIntent(intent)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.onSharedText(it) }
            Intent.ACTION_VIEW -> intent.data?.let { vm.openHtmlFile(it) }
        }
    }

    // ---- ActivityActions -------------------------------------------------------------------
    override fun pickHtmlFile() = openHtml.launch(arrayOf("text/html", "application/xhtml+xml", "text/plain", "application/octet-stream"))

    override fun pickOutputFolder() = pickOutput.launch(vm.settings.value.outputTreeUri?.let(Uri::parse))

    override fun pickInputFolder() = pickInput.launch(vm.settings.value.inputTreeUri?.let(Uri::parse))

    override fun askInputFolder(initial: Uri?) {
        vm.snackbar(Str.s(R.string.msg_grant_folder))
        pickInput.launch(initial?.let { runCatching { DocumentsContract.buildTreeDocumentUri(it.authority, DocumentsContract.getDocumentId(it)) }.getOrNull() ?: it })
    }

    override fun exportLog(file: File) {
        pendingLog = file
        createLog.launch(file.name)
    }

    override fun shareFile(file: File, mime: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, Str.s(R.string.share)))
    }

    override fun changeLanguage(tag: String) {
        AppLanguage.set(this, tag)
        vm.container.log.i("App", "Sprache geändert: $tag")
        applyLanguage()
    }

    private fun applyLanguage() {
        ExportForegroundService.createChannel(this) // channel name in the new language
        recreate()
    }

    override fun exitApp() {
        vm.prepareExit()
        finishAndRemoveTask()
        // end the process as well, so that the next start counts as a restart (debug protocol window)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 400)
    }

    override fun openUri(uri: Uri, mime: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    }
}
