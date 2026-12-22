package hub.nulls.nulltone.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import hub.nulls.nulltone.R
import hub.nulls.nulltone.data.Prefs
import hub.nulls.nulltone.data.ThemeMode
import hub.nulls.nulltone.data.artAt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalTextApi::class)
private fun family(res: Int, vararg weights: Int) = FontFamily(weights.map {
    Font(res, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})
/** Titles and lyrics. */
val Display = family(R.font.gabarito, 500, 600, 700, 800)
/** Everything else. */
val Text = family(R.font.hanken, 400, 500, 600, 700)

private val Dark = darkColorScheme(
    primary = Color(0xFFFF9A70), onPrimary = Color(0xFF3A1303),
    primaryContainer = Color(0xFF5B2A15), onPrimaryContainer = Color(0xFFFFDCCD),
    secondary = Color(0xFFA5CDBD), onSecondary = Color(0xFF0E3529),
    secondaryContainer = Color(0xFF24463B), onSecondaryContainer = Color(0xFFCFEDE1),
    background = Color(0xFF0F1815), onBackground = Color(0xFFE7EDE6),
    surface = Color(0xFF0F1815), onSurface = Color(0xFFE7EDE6),
    surfaceVariant = Color(0xFF22302B), onSurfaceVariant = Color(0xFFA6B5AD),
    surfaceContainerLowest = Color(0xFF0B120F), surfaceContainerLow = Color(0xFF14201C), surfaceContainer = Color(0xFF192621),
    surfaceContainerHigh = Color(0xFF202F29), surfaceContainerHighest = Color(0xFF293A33),
    outline = Color(0xFF6E8078), outlineVariant = Color(0xFF2E3F38), error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    inverseSurface = Color(0xFFDCE6DE), inverseOnSurface = Color(0xFF14201B), inversePrimary = Color(0xFFAE4319),
)
private val Light = lightColorScheme(
    primary = Color(0xFFAE4319), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDCCD), onPrimaryContainer = Color(0xFF3A1303),
    secondary = Color(0xFF2E6554), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCBE5D9), onSecondaryContainer = Color(0xFF0B2F24),
    background = Color(0xFFF0F3EC), onBackground = Color(0xFF14201B),
    surface = Color(0xFFF0F3EC), onSurface = Color(0xFF14201B),
    surfaceVariant = Color(0xFFDDE4DB), onSurfaceVariant = Color(0xFF4E5E56),
    surfaceContainerLowest = Color(0xFFFBFCF8), surfaceContainerLow = Color(0xFFF7F9F4), surfaceContainer = Color(0xFFE7ECE3),
    surfaceContainerHigh = Color(0xFFE0E6DC), surfaceContainerHighest = Color(0xFFD7DFD4),
    outline = Color(0xFF72827A), outlineVariant = Color(0xFFC4CFC5),
    inverseSurface = Color(0xFF1C2B25), inverseOnSurface = Color(0xFFE7EDE6), inversePrimary = Color(0xFFFF9A70),
)

private val Type = Typography(
    displaySmall = TextStyle(fontFamily = Display, fontWeight = FontWeight(800), fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.02).em),
    headlineMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight(700), fontSize = 26.sp, lineHeight = 31.sp, letterSpacing = (-0.01).em),
    headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight(700), fontSize = 22.sp, lineHeight = 27.sp),
    titleLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight(700), fontSize = 20.sp, lineHeight = 25.sp),
    titleMedium = TextStyle(fontFamily = Text, fontWeight = FontWeight(600), fontSize = 16.sp, lineHeight = 21.sp),
    titleSmall = TextStyle(fontFamily = Text, fontWeight = FontWeight(600), fontSize = 14.sp, lineHeight = 19.sp),
    bodyLarge = TextStyle(fontFamily = Text, fontWeight = FontWeight(500), fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = Text, fontWeight = FontWeight(400), fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Text, fontWeight = FontWeight(400), fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Text, fontWeight = FontWeight(600), fontSize = 14.sp, lineHeight = 19.sp),
    labelMedium = TextStyle(fontFamily = Text, fontWeight = FontWeight(600), fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = Text, fontWeight = FontWeight(600), fontSize = 11.sp, lineHeight = 15.sp),
)

@Composable
fun isDark(mode: ThemeMode) = when (mode) { ThemeMode.System -> isSystemInDarkTheme(); ThemeMode.Light -> false; ThemeMode.Dark -> true }

@Composable
fun NulltoneTheme(dark: Boolean, prefs: Prefs = Prefs(), content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = remember(dark, prefs.accent, prefs.pureBlack) {
        val own = if (dark) Dark else Light
        (prefs.accent?.let { schemeOf(it, dark, own) } ?: own).let { if (dark && prefs.pureBlack) it.onBlack() else it }
    }, typography = Type,
    shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp)),
    content = content,
)

/** The player's colours, taken from the cover. Always deep, so lyrics read the same over any artwork. */
@Immutable
data class Tint(val base: Color, val lift: Color, val accent: Color, val ink: Color = Color(0xFFF6F4EF)) {
    val soft get() = ink.copy(alpha = .68f)
    val faint get() = ink.copy(alpha = .16f)
    companion object { val Default = Tint(Color(0xFF10261F), Color(0xFF1C4438), Color(0xFFFF9A70)) }
}

private val tints = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, Tint>(32, .75f, true) {
    override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Tint>?) = size > 60
})

@Composable
fun rememberTint(art: String?): Tint {
    val context = LocalContext.current
    var tint by remember { mutableStateOf(art?.let { tints[it] } ?: Tint.Default) }
    LaunchedEffect(art) {
        if (art == null) { tint = Tint.Default; return@LaunchedEffect }
        tint = tints[art] ?: withContext(Dispatchers.Default) {
            val result = SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(artAt(art, 120)).size(120).allowHardware(false).build())
            (result as? SuccessResult)?.image?.toBitmap()?.let { tintOf(Palette.from(it).maximumColorCount(16).generate()) }
        }?.also { tints[art] = it } ?: tint
    }
    return tint
}

/** The player's own colours: from the cover or the picked colour, and on black when that's wanted. */
@Composable
fun rememberPlayerTint(art: String?, prefs: Prefs, dark: Boolean): Tint {
    val cover = rememberTint(art)
    return remember(cover, prefs.playerFromCover, prefs.accent, prefs.pureBlack, dark) {
        (if (prefs.playerFromCover) cover else prefs.accent?.tint() ?: Tint.Default).let { if (dark && prefs.pureBlack) it.copy(base = Color.Black, lift = androidx.compose.ui.graphics.lerp(it.lift, Color.Black, .55f)) else it }
    }
}

internal fun tintOf(p: Palette): Tint {
    // Weigh how much of the cover a colour fills against how colourful it is.
    val s = p.swatches.maxByOrNull { it.population.toDouble().let(Math::sqrt) * (.12 + it.hsl[1] * (1 - Math.abs(it.hsl[2] - .5f))) } ?: return Tint.Default
    val hue = s.hsl[0]; val sat = s.hsl[1]
    if (sat < .1f) return Tint(Color.hsl(hue, .05f, .11f), Color.hsl(hue, .06f, .24f), Color.hsl(hue, .10f, .86f))
    return Tint(Color.hsl(hue, (sat * .7f).coerceIn(.25f, .5f), .11f), Color.hsl(hue, (sat * .8f).coerceIn(.28f, .55f), .27f), Color.hsl(hue, sat.coerceIn(.55f, .85f), .77f))
}

