package app.daybook

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.daybook.reminders.Channels
import app.daybook.ui.DaybookRoot
import app.daybook.ui.LaunchRequest
import app.daybook.ui.theme.DaybookTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val requests = MutableStateFlow<LaunchRequest?>(null)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { promptFullScreenOnce() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        val c = container
        setContent {
            val settings by c.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            DaybookTheme(settings?.theme, app.daybook.ui.theme.Palette.of(settings?.palette)) {
                settings?.let { DaybookRoot(c, it, requests) }
            }
        }
        if (savedInstanceState == null) {
            if (Build.VERSION.SDK_INT >= 33 && !Channels.canPost(this)) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else promptFullScreenOnce()
        }
    }

    override fun onStart() { super.onStart(); inForeground = true }
    override fun onStop() { super.onStop(); inForeground = false }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1).takeIf { it > 0 }
        val tab = intent.getIntExtra(EXTRA_TAB, -1).takeIf { it >= 0 }
        if (taskId != null || tab != null) requests.value = LaunchRequest(taskId, tab)
    }

    /** Android 14+ may not grant full-screen intents to new installs; open that screen once. */
    private fun promptFullScreenOnce() {
        lifecycleScope.launch {
            val s = container.settings
            if (s.current().fullScreenPrompted) return@launch
            s.setFullScreenPrompted()
            if (Build.VERSION.SDK_INT >= 34 && !Channels.canUseFullScreen(this@MainActivity)) {
                runCatching {
                    startActivity(
                        Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")),
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_TAB = "tab"

        /** Daybook is on screen, so it may open the focus card directly. */
        @Volatile var inForeground = false
            private set
    }
}
