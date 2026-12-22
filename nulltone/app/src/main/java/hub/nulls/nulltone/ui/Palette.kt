package hub.nulls.nulltone.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import hub.nulls.nulltone.data.Accent
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** OKLCH, where equal lightness looks equally light in every hue, so any picked colour stays readable. */
internal fun oklch(l: Float, c: Float, hue: Float): Color {
    fun linear(k: Float): FloatArray {
        val a = k * cos(Math.toRadians(hue.toDouble())); val b = k * sin(Math.toRadians(hue.toDouble()))
        val x = (l + .3963377774 * a + .2158037573 * b).pow(3); val y = (l - .1055613458 * a - .0638541728 * b).pow(3); val z = (l - .0894841775 * a - 1.2914855480 * b).pow(3)
        return floatArrayOf((4.0767416621 * x - 3.3077115913 * y + .2309699292 * z).toFloat(), (-1.2684380046 * x + 2.6097574011 * y - .3413193965 * z).toFloat(), (-.0041960863 * x - .7034186147 * y + 1.7076147010 * z).toFloat())
    }
    // Some colours don't exist on a screen at full strength; ease off until they do.
    var lo = 0f; var hi = c
    fun fits(k: Float) = linear(k).all { it in -.0005f..1.0005f }
    if (!fits(c)) repeat(14) { val mid = (lo + hi) / 2; if (fits(mid)) lo = mid else hi = mid } else lo = c
    val (r, g, b) = linear(lo).map { v -> v.coerceIn(0f, 1f).let { if (it <= .0031308f) it * 12.92f else 1.055f * it.pow(1 / 2.4f) - .055f }.coerceIn(0f, 1f) }
    return Color(r, g, b)
}

private val Accent.strength get() = vivid.coerceIn(0f, 1f) * .19f

internal fun Accent.swatch() = oklch(.68f, strength, hue)

internal fun schemeOf(a: Accent, dark: Boolean, from: ColorScheme): ColorScheme {
    val k = a.strength; fun c(l: Float, part: Float) = oklch(l, k * part, a.hue)
    return if (dark) from.copy(
        primary = c(.80f, .9f), onPrimary = c(.25f, .5f), primaryContainer = c(.39f, .7f), onPrimaryContainer = c(.92f, .35f),
        secondary = c(.82f, .4f), onSecondary = c(.28f, .3f), secondaryContainer = c(.36f, .35f), onSecondaryContainer = c(.92f, .2f),
        background = c(.195f, .1f), onBackground = c(.94f, .04f), surface = c(.195f, .1f), onSurface = c(.94f, .04f), surfaceVariant = c(.30f, .14f), onSurfaceVariant = c(.76f, .13f),
        surfaceContainerLowest = c(.165f, .09f), surfaceContainerLow = c(.225f, .11f), surfaceContainer = c(.25f, .12f), surfaceContainerHigh = c(.285f, .13f), surfaceContainerHighest = c(.33f, .14f),
        outline = c(.58f, .13f), outlineVariant = c(.36f, .14f), inverseSurface = c(.91f, .05f), inverseOnSurface = c(.22f, .1f), inversePrimary = c(.50f, .9f),
        surfaceTint = c(.80f, .9f), surfaceBright = c(.38f, .13f), surfaceDim = c(.195f, .1f),
    ) else from.copy(
        primary = c(.50f, .9f), onPrimary = Color.White, primaryContainer = c(.91f, .35f), onPrimaryContainer = c(.27f, .6f),
        secondary = c(.47f, .4f), onSecondary = Color.White, secondaryContainer = c(.89f, .25f), onSecondaryContainer = c(.28f, .4f),
        background = c(.96f, .05f), onBackground = c(.22f, .12f), surface = c(.96f, .05f), onSurface = c(.22f, .12f), surfaceVariant = c(.90f, .09f), onSurfaceVariant = c(.46f, .14f),
        surfaceContainerLowest = c(.99f, .02f), surfaceContainerLow = c(.975f, .035f), surfaceContainer = c(.94f, .07f), surfaceContainerHigh = c(.92f, .08f), surfaceContainerHighest = c(.895f, .09f),
        outline = c(.60f, .13f), outlineVariant = c(.83f, .1f), inverseSurface = c(.28f, .1f), inverseOnSurface = c(.94f, .04f), inversePrimary = c(.80f, .9f),
        surfaceTint = c(.50f, .9f), surfaceBright = c(.98f, .03f), surfaceDim = c(.88f, .08f),
    )
}

/** True black where the screen is empty, so OLED pixels switch off. Raised surfaces keep a trace of colour to stay distinct. */
internal fun ColorScheme.onBlack(): ColorScheme { fun d(c: Color) = lerp(c, Color.Black, .42f)
    return copy(
    background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black, surfaceDim = Color.Black,
    surfaceContainerLow = d(surfaceContainerLow), surfaceContainer = d(surfaceContainer), surfaceContainerHigh = d(surfaceContainerHigh), surfaceContainerHighest = d(surfaceContainerHighest)) }

internal fun Accent.tint() = Tint(oklch(.19f, strength * .35f, hue), oklch(.35f, strength * .5f, hue), oklch(.82f, strength * .8f, hue))
