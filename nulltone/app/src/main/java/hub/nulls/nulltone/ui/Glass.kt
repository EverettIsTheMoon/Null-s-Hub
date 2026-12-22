package hub.nulls.nulltone.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp

val canBlur = Build.VERSION.SDK_INT >= 31

/** Something drawn on screen that glass can look through to. */
class Behind internal constructor(internal val layer: GraphicsLayer) { internal var at by mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }

@Composable
fun rememberBehind(): Behind { val layer = rememberGraphicsLayer(); return remember(layer) { Behind(layer) } }

/** Null while liquid glass is off. */
val LocalGlass = compositionLocalOf<Behind?> { null }

/** Blur arrived in Android 12 and shaders that can bend light in 13. Before that, glass is just see-through colour. */
val glassNote = when { Build.VERSION.SDK_INT >= 33 -> null; Build.VERSION.SDK_INT >= 31 -> "Frosted on this phone; Android 13 adds bent edges"; else -> "Only see-through on this phone; Android 12 adds blur" }

/** Draws as usual while keeping a live copy in [b]. Glass using [b] must sit outside this content, never within it. */
fun Modifier.seenThrough(b: Behind, background: Color = Color.Transparent): Modifier = onGloballyPositioned { b.at = it }.drawWithContent {
    b.layer.record { drawRect(background); this@drawWithContent.drawContent() }
    drawLayer(b.layer)
}

/** A pane that blurs, brightens and, near its edge, bends whatever is behind it. [overPage] when that can be anything, not a calm backdrop. */
fun Modifier.glass(behind: Behind, shape: CornerBasedShape, color: Color, overPage: Boolean = true): Modifier = composed {
    val pane = rememberGraphicsLayer(); var at by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    val lens = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(LENS) else null }
    onGloballyPositioned { at = it }.clip(shape).drawWithContent {
        val radius = shape.topStart.toPx(size, this).coerceAtMost(size.minDimension / 2)
        val from = at?.takeIf { it.isAttached }; val to = behind.at?.takeIf { it.isAttached }
        if (from != null && to != null) {
            val o = to.localPositionOf(from, Offset.Zero)
            if (Build.VERSION.SDK_INT >= 31) pane.renderEffect = effect(size, radius, 7.dp.toPx(), 14.dp.toPx().coerceAtMost(size.minDimension / 2), 22.dp.toPx(), lens).asComposeRenderEffect()
            pane.record { translate(-o.x, -o.y) { drawLayer(behind.layer) } }
            drawLayer(pane)
        }
        // Without blur, busy covers underneath would make labels unreadable.
        drawRect(if (Build.VERSION.SDK_INT >= 31 || !overPage) color else color.copy(alpha = maxOf(color.alpha, .9f)))
        drawContent()
        // A faint dark line first, so glass still has an edge on a pale page.
        drawRoundRect(Color.Black.copy(alpha = .10f), cornerRadius = CornerRadius(radius), style = Stroke(1.5f.dp.toPx()))
        // Light catching the rim: strongest at the top, and a little on the far edge.
        val w = 1.dp.toPx()
        drawRoundRect(Brush.verticalGradient(0f to Color.White.copy(alpha = .5f), .45f to Color.White.copy(alpha = .08f), 1f to Color.White.copy(alpha = .22f)), Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(radius - w / 2), style = Stroke(w))
    }
}

@RequiresApi(31)
private fun effect(size: Size, radius: Float, blur: Float, rim: Float, bend: Float, lens: Any?): RenderEffect {
    val vivid = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.5f) }))
    val soft = RenderEffect.createBlurEffect(blur, blur, vivid, Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT < 33 || lens !is RuntimeShader) return soft
    lens.setFloatUniform("size", size.width, size.height); lens.setFloatUniform("radius", radius); lens.setFloatUniform("rim", rim); lens.setFloatUniform("bend", bend)
    return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(lens, "content"), soft)
}

// Treats the edge as a quarter-round bevel: the closer to the rim, the further in the light seems to come from.
private const val LENS = """
uniform shader content; uniform float2 size; uniform float radius; uniform float rim; uniform float bend;
half4 main(float2 xy) {
    float2 h = size * .5; float2 p = xy - h; float2 q = abs(p) - (h - radius);
    float inside = radius - length(max(q, 0.)) - min(max(q.x, q.y), 0.);
    if (inside >= rim) return content.eval(xy);
    float t = 1. - clamp(inside / rim, 0., 1.);
    float push = bend * (1. - sqrt(max(0., 1. - t * t)));
    float2 n = (q.x > 0. && q.y > 0.) ? normalize(q) : (q.x > q.y ? float2(1., 0.) : float2(0., 1.));
    return content.eval(clamp(xy - n * sign(p) * push, float2(0.), size));
}"""
