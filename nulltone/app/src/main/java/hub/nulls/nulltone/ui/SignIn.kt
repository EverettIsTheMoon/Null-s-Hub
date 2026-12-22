package hub.nulls.nulltone.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import hub.nulls.nulltone.data.Account
import hub.nulls.nulltone.data.MUSIC
import hub.nulls.nulltone.data.get
import hub.nulls.nulltone.data.str
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive

private const val START = "https://accounts.google.com/ServiceLogin?service=youtube&passive=true&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26next%3Dhttps%253A%252F%252Fmusic.youtube.com%252F"
/** The page knows which account and channel it opened with. */
private const val WHO = "JSON.stringify({user:String(window.ytcfg&&ytcfg.get('SESSION_INDEX')||0),channel:window.ytcfg&&ytcfg.get('DELEGATED_SESSION_ID')||null})"

internal fun accountFrom(js: String?, agent: String): Account {
    // The WebView hands back a JSON string that itself holds JSON.
    val e = runCatching { Json.parseToJsonElement(Json.parseToJsonElement(js.orEmpty()).jsonPrimitive.content) }.getOrNull()
    return Account("", authUser = e["user"].str?.takeIf { it.toIntOrNull() != null } ?: "0", channel = e["channel"].str?.ifBlank { null }, agent = agent)
}

/** Google's own sign-in page. The password goes to Google; the app only ever holds the session that comes back. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SignInScreen(onBack: () -> Unit) {
    val ui = LocalUi.current; val scope = rememberCoroutineScope()
    var web by remember { mutableStateOf<WebView?>(null) }; var host by remember { mutableStateOf("accounts.google.com") }
    var loading by remember { mutableStateOf(true) }; var checking by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }

    fun finish(view: WebView) {
        if (checking) return
        checking = true; problem = null
        view.evaluateJavascript(WHO) { js -> scope.launch {
            try {
                val a = ui.app.catalog.identify(accountFrom(js, view.settings.userAgentString))
                CookieManager.getInstance().flush(); ui.app.session.begin(a); ui.accountChanged()
                ui.player.say("Signed in as ${a.name}"); onBack()
            } catch (e: java.io.IOException) { problem = if (e is hub.nulls.nulltone.data.SignedOut) "Google didn't confirm the sign-in." else explain(e); checking = false }
        } }
    }

    BackHandler(web?.canGoBack() == true && !checking) { web?.goBack() }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = LocalDock.current).imePadding()) {
        TopBar("Sign in with Google", onBack)
        Row(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(host, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (loading || checking) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
        Box(Modifier.weight(1f)) {
            AndroidView({ c -> WebView(c).apply {
                settings.javaScriptEnabled = true; settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    // Only web pages: links into other apps would leave the sign-in half done.
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme != "https"
                    override fun onPageStarted(v: WebView, url: String?, icon: android.graphics.Bitmap?) { loading = true; host = android.net.Uri.parse(url.orEmpty()).host ?: host }
                    override fun onPageFinished(v: WebView, url: String?) { loading = false; if (url?.startsWith(MUSIC) == true && ui.app.session.hasCookies()) finish(v) }
                    override fun onReceivedError(v: WebView, r: WebResourceRequest, e: android.webkit.WebResourceError) { if (r.isForMainFrame) problem = "The page didn't load. ${e.description}" }
                }
                loadUrl(START); web = this
            } }, Modifier.fillMaxSize(), onRelease = { it.stopLoading(); it.destroy() })
            when { problem != null -> Surface(Modifier.fillMaxSize()) { Message(Icons.Rounded.CloudOff, "Couldn't sign in", problem!!, action = "Try again") { problem = null; web?.loadUrl(START) } }
                checking -> Surface(Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Signing in", style = MaterialTheme.typography.titleMedium) } } }
        }
    }
}
