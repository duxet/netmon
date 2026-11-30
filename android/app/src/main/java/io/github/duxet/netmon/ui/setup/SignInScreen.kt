package io.github.duxet.netmon.ui.setup

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.duxet.netmon.container
import io.github.duxet.netmon.data.describe
import io.github.duxet.netmon.data.hasSessionCookie
import io.github.duxet.netmon.data.settings.AuthMode
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Where netmon sends the WebView once signing in is done: a page the app recognizes. */
private const val SIGNED_IN_PATH = "api/session"

/**
 * Signs in with netmon's single sign-on in a WebView: netmon sends it to the
 * identity provider and back, and then sets its session cookie, which the
 * app's requests share with the WebView.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SignInScreen(url: HttpUrl, onDone: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var finishing by remember { mutableStateOf(false) }

    val signedIn = url.resolve(SIGNED_IN_PATH)!!
    val start = url.newBuilder().addPathSegments("auth/login").addQueryParameter("next", "/$SIGNED_IN_PATH").build()

    fun finish() {
        if (finishing) return
        finishing = true
        scope.launch {
            try {
                val session = context.container.api(url, session = true).session()
                if (session.user == null) {
                    error = "netmon didn't sign you in. Try again."
                    finishing = false
                    return@launch
                }
                context.container.settings.saveServer(url, AuthMode.Session)
                onDone()
            } catch (e: Exception) {
                error = e.describe()
                finishing = false
            }
        }
    }

    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onCancel()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sign in to ${url.host}") },
                navigationIcon = { IconButton(onClick = onCancel) { Icon(Icons.Outlined.Close, "Cancel") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (loading || finishing) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let {
                Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            }
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        CookieManager.getInstance().setAcceptCookie(true)
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView, pageUrl: String?, favicon: Bitmap?) {
                                    loading = true
                                }

                                override fun onPageFinished(view: WebView, pageUrl: String?) {
                                    loading = false
                                    val page = pageUrl?.toHttpUrlOrNull() ?: return
                                    if (page.encodedPath != signedIn.encodedPath) return
                                    error = when {
                                        // netmon sends people back to its public_url, whose cookie is for that address.
                                        page.host != signedIn.host ->
                                            "netmon signed you in at ${page.host}. Connect the app to that address to sign in."
                                        hasSessionCookie(url) -> null.also { finish() }
                                        else -> "netmon didn't sign you in. Try again."
                                    }
                                }
                            }
                            loadUrl(start.toString())
                            webView = this
                        }
                    },
                    onRelease = { it.destroy() },
                )
            }
        }
    }
}
