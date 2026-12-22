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

@Serializable
data class Prefs(
    val theme: ThemeMode = ThemeMode.System,
    val wifiQuality: Quality = Quality.High,
    val mobileQuality: Quality = Quality.Balanced,
    val downloadQuality: Quality = Quality.High,
    val downloadOnWifiOnly: Boolean = true,
    val autoRadio: Boolean = true,
    val skipSilence: Boolean = false,
    val cacheMb: Int = 1024,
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
