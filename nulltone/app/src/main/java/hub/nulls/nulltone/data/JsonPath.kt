package hub.nulls.nulltone.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Tolerant navigation: YouTube Music reshapes its responses often, and a missing
// field should cost one item, never the whole page.

operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
operator fun JsonElement?.get(index: Int): JsonElement? = (this as? JsonArray)?.getOrNull(index)
fun JsonElement?.at(vararg keys: String): JsonElement? = keys.fold(this) { e, k -> e[k] }
val JsonElement?.str: String? get() = (this as? JsonPrimitive)?.contentOrNull
val JsonElement?.list: List<JsonElement> get() = (this as? JsonArray) ?: emptyList()

fun JsonElement?.findAll(key: String): Sequence<JsonElement> = sequence {
    when (val e = this@findAll) {
        is JsonObject -> for ((k, v) in e) { if (k == key) yield(v); yieldAll(v.findAll(key)) }
        is JsonArray -> for (v in e) yieldAll(v.findAll(key))
        else -> Unit
    }
}
fun JsonElement?.find(key: String): JsonElement? = findAll(key).firstOrNull()

data class Run(val text: String, val browseId: String?, val pageType: String?)

val JsonElement?.runs: List<Run>
    get() = this["runs"].list.map {
        val b = it.at("navigationEndpoint", "browseEndpoint")
        Run(it["text"].str.orEmpty(), b["browseId"].str, b.pageType)
    }
val JsonElement?.text: String get() = this["simpleText"].str ?: runs.joinToString("") { it.text }
val JsonElement?.pageType: String?
    get() = at("browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig", "pageType").str
val JsonElement?.thumb: String?
    get() = find("thumbnails").list.lastOrNull()["url"].str?.let { if (it.startsWith("//")) "https:$it" else it }
