package hub.nulls.nulltone.data

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Request
import okhttp3.Response
import java.security.MessageDigest

const val MUSIC = "https://music.youtube.com"

/** Who is signed in. The sign-in itself stays in the system WebView's cookie store and is never copied anywhere else. */
@Serializable
data class Account(
    val name: String, val handle: String = "", val photo: String? = null,
    /** Which of the browser's signed-in accounts this is, and the channel being used, when it's a brand channel. */
    val authUser: String = "0", val channel: String? = null, val agent: String = WEB_AGENT,
)

interface Cookies {
    fun get(): String?
    fun put(cookie: String)
    fun clear()
}

object WebCookies : Cookies {
    override fun get(): String? = CookieManager.getInstance().getCookie(MUSIC)
    override fun put(cookie: String) = CookieManager.getInstance().setCookie(MUSIC, cookie)
    override fun clear() { CookieManager.getInstance().run { removeAllCookies(null); flush() }; WebStorage.getInstance().deleteAllData() }
}

class Session(context: Context, private val cookies: Cookies = WebCookies) {
    private val store = context.getSharedPreferences("account", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val who = MutableStateFlow(store.getString("account", null)?.let { runCatching { json.decodeFromString<Account>(it) }.getOrNull() })
    val account = who.asStateFlow()
    private val stale = MutableStateFlow(false)
    /** Google ended the sign-in. Everything public carries on working without it. */
    val expired = stale.asStateFlow()
    val active get() = who.value != null && !stale.value

    /** True once every liked song has been brought over, so later checks only need the newest. */
    var likesImported: Boolean
        get() = store.getBoolean("likes", false)
        set(v) = store.edit { putBoolean("likes", v) }

    fun hasCookies() = secret(cookies.get()) != null

    fun begin(a: Account) {
        val same = who.value?.let { it.name == a.name && it.channel == a.channel && it.handle == a.handle } == true
        stale.value = false; who.value = a
        store.edit { putString("account", json.encodeToString(a)); if (!same) remove("likes") }
    }

    fun end() { who.value = null; stale.value = false; store.edit { clear() }; cookies.clear() }
    fun expire() { if (who.value != null) stale.value = true }

    /** Adds what YouTube Music's own site sends with each request. Returns false when there is nothing to sign with. */
    fun sign(b: Request.Builder, a: Account, nowSec: Long = System.currentTimeMillis() / 1000): Boolean {
        val all = cookies.get() ?: return false
        val key = secret(all) ?: return false
        b.header("Cookie", all).header("Authorization", "SAPISIDHASH ${nowSec}_${hash("$nowSec $key $MUSIC")}")
            .header("X-Goog-AuthUser", a.authUser).header("X-Origin", MUSIC).header("User-Agent", a.agent)
        a.channel?.let { b.header("X-Goog-PageId", it) }
        return true
    }

    /** Google refreshes the sign-in as it's used; without these it would lapse sooner. */
    fun keep(r: Response) = r.headers("Set-Cookie").forEach(cookies::put)

    companion object {
        internal fun secret(all: String?): String? = all?.split(';')?.map { it.trim() }?.let { c ->
            listOf("SAPISID=", "__Secure-3PAPISID=").firstNotNullOfOrNull { n -> c.firstOrNull { it.startsWith(n) }?.removePrefix(n)?.ifEmpty { null } }
        }
        internal fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
