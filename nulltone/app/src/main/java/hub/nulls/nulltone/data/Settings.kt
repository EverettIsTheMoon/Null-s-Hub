package hub.nulls.nulltone.data

import android.content.Context
import androidx.core.content.edit
import hub.nulls.nulltone.lyrics.DEFAULT_SOURCES
import hub.nulls.nulltone.lyrics.LyricsSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark") }

/** A picked colour: [hue] in degrees, [vivid] from grey (0) to as strong as the screen can show (1). */
@Serializable
data class Accent(val hue: Float, val vivid: Float = .8f)

@Serializable
data class Prefs(
    val theme: ThemeMode = ThemeMode.System,
    val wifiQuality: Quality = Quality.High,
    val mobileQuality: Quality = Quality.High,
    val downloadQuality: Quality = Quality.Kbps320,
    /** Which side of the Downloads page was open last. */
    val downloadsByAlbum: Boolean = false,
    val downloadOnWifiOnly: Boolean = true,
    val autoRadio: Boolean = true,
    val skipSilence: Boolean = false,
    val cacheMb: Int = 1024,
    val glass: Boolean = false,
    val pureBlack: Boolean = false,
    /** Null keeps Nulltone's own colours. */
    val accent: Accent? = null,
    val playerFromCover: Boolean = true,
    val syncLikes: Boolean = true,
    val sources: List<LyricsSource> = DEFAULT_SOURCES,
)

class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val state = MutableStateFlow(
        store.getString("prefs", null)?.let { runCatching { json.decodeFromString<Prefs>(it) }.getOrNull() } ?: Prefs()
    )
    val flow: StateFlow<Prefs> = state.asStateFlow()
    val now: Prefs get() = state.value

    fun edit(change: (Prefs) -> Prefs) {
        state.update(change)
        store.edit { putString("prefs", json.encodeToString(state.value)) }
    }
}
