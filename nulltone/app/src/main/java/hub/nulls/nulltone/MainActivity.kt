package hub.nulls.nulltone

import android.Manifest
import android.content.Intent
import android.graphics.Color.TRANSPARENT
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import hub.nulls.nulltone.ui.Root
import hub.nulls.nulltone.ui.UiState

class MainActivity : ComponentActivity() {
    private val ui: UiState by viewModels { viewModelFactory { initializer { UiState() } } }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.auto(TRANSPARENT, TRANSPARENT), SystemBarStyle.auto(TRANSPARENT, TRANSPARENT))
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        setContent { Root(ui) }
        if (savedInstanceState == null) {
            handle(intent)
            if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(i: Intent) {
        if (i.getBooleanExtra(OPEN_PLAYER, false)) ui.openPlayer++
        if (i.type?.startsWith("audio/") == true) {
            // Only what another app handed over; never a path inside our own storage.
            val files = (if (i.action == Intent.ACTION_SEND_MULTIPLE) androidx.core.content.IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, android.net.Uri::class.java) else listOfNotNull(androidx.core.content.IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, android.net.Uri::class.java)))
                .orEmpty().filter { it.scheme == "content" }
            if (files.isNotEmpty()) ui.importSongs(files)
            return
        }
        val text = when (i.action) { Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT); Intent.ACTION_VIEW -> i.dataString; else -> null } ?: return
        // Wait for navigation to exist when the link is what launched the app.
        window.decorView.post { if (!ui.openLink(text)) ui.player.say("That link isn't something Nulltone can open") }
    }

    companion object { const val OPEN_PLAYER = "open_player" }
}
