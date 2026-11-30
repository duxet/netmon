package io.github.duxet.netmon

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.duxet.netmon.notifications.AlertNotifications
import io.github.duxet.netmon.ui.NetmonApp
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** An alert whose notification was tapped, until its page is open. */
    private val openAlert = MutableStateFlow<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent {
            NetmonApp(openAlert = openAlert, onAlertOpened = { openAlert.value = null })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val id = intent?.getLongExtra(AlertNotifications.EXTRA_ALERT_ID, -1L) ?: -1L
        if (id >= 0) openAlert.value = id
    }
}
