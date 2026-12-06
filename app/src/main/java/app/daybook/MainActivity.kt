package app.daybook

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.daybook.reminders.Channels
import app.daybook.ui.DaybookRoot
import app.daybook.ui.LaunchRequest
import app.daybook.ui.theme.DaybookTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val requests = MutableStateFlow<LaunchRequest?>(null)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        val c = container
        setContent {
            val settings by c.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            DaybookTheme(settings?.theme) {
                settings?.let { DaybookRoot(c, it, requests) }
            }
        }
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= 33 && !Channels.canPost(this)) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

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

    companion object {
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_TAB = "tab"
    }
}
