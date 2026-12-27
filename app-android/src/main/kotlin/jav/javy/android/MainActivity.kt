package jav.javy.android

import jav.javy.tr
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import jav.dcm.android.Grants
import jav.dcm.android.SpecialAccess
import jav.javy.JavyApp
import jav.javy.JavyTheme
import jav.javy.Page

/** The dashboard: blob, live text, answers, the type box; Settings and Customize one tap away. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLanguage.sync(this)   // app info → Language may have changed
        // See-through bars (owner: the home page's gradient goes under the status bar); each page pads itself for them.
        enableEdgeToEdge(statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        val missing = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            addAll(SpecialAccess.basePermissions())
        }.distinct().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) JavyService.start(this) else requestPermissions(missing.toTypedArray(), PERMS)

        val javy = JavyRuntime.get(this)
        val prefs = getSharedPreferences("javy", Context.MODE_PRIVATE)
        setContent {
            var page by remember { mutableStateOf(if (intent?.getStringExtra(EXTRA_PAGE) == "settings") Page.SETTINGS else Page.HOME) }
            pageSetter = { page = it }
            androidx.compose.runtime.LaunchedEffect(page) { Visible.homePage = page == Page.HOME }
            var ask by remember { mutableStateOf(!prefs.getBoolean("askedAssistant", false) && !AssistantRole.held(this)) }
            BackHandler(enabled = page != Page.HOME) { page = Page.HOME }
            Box(Modifier.fillMaxSize().background(jav.javy.JavyBackground)) {
                JavyApp(javy, Modifier.fillMaxSize(), page = page, onPage = { page = it }, tabs = true)   // bottom tabs (owner)
            }
            if (ask) JavyTheme {
                fun done() { prefs.edit().putBoolean("askedAssistant", true).apply(); ask = false }
                AlertDialog(
                    onDismissRequest = { done() },
                    title = { Text(tr("Make Javy your assistant?")) },
                    text = { Text(tr("Then holding the power button, or the assistant gesture, opens Jav over any app.")) },
                    confirmButton = { TextButton({ done(); AssistantRole.request(this@MainActivity) }) { Text(tr("Set as default")) } },
                    dismissButton = { TextButton({ done() }) { Text(tr("Not now")) } },
                )
            }
        }
    }

    private var pageSetter: (Page) -> Unit = {}
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getStringExtra(EXTRA_PAGE) == "settings") pageSetter(Page.SETTINGS)
    }

    override fun onStart() { super.onStart(); Visible.homeShown = true }
    override fun onStop() { Visible.homeShown = false; super.onStop() }
    override fun onResume() { super.onResume(); Visible.main = true; Visible.activity = java.lang.ref.WeakReference(this); Grants.attach(this) }
    override fun onPause() { Visible.main = false; Grants.detach(this); super.onPause() }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        // Android refuses the assistant role prompt on many phones: then its settings page is the way.
        if (requestCode == AssistantRole.REQUEST && !AssistantRole.held(this)) AssistantRole.openSettings(this)
        if (requestCode == PICK) { picking?.complete(if (resultCode == RESULT_OK) data?.data else null); picking = null }
    }

    private var picking: kotlinx.coroutines.CompletableDeferred<android.net.Uri?>? = null
    /** Android's file picker (workflow import): the picked file's text, null if cancelled. */
    suspend fun pickText(): String? {
        val d = kotlinx.coroutines.CompletableDeferred<android.net.Uri?>()
        picking?.complete(null); picking = d
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK)
        val uri = d.await() ?: return null
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        @Suppress("DEPRECATION") super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMS) JavyService.start(this)
    }

    companion object { private const val PERMS = 7701; private const val PICK = 7702 }
}

/** Extra for MainActivity: "settings" opens it on the Settings page ("Jav, open your settings"). */
const val EXTRA_PAGE = "page"
