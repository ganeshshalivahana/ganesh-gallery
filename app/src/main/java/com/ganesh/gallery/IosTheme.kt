package com.ganesh.gallery

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

data class IosPalette(
    val isDark: Boolean,
    val glassTint: Float = 0.5f, // 0 ultraclear .. 1 fully tinted (iOS 27 Liquid Glass settings)
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val blue: Color,
    val green: Color,
    val red: Color,
    val amber: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val separator: Color,
    val switchOffTrack: Color
) {
    val glassFillTop: Color
        get() = if (isDark) Color(0xFF3A3C44).copy(alpha = 0.16f + glassTint * 0.36f)
        else Color(0xFFFFFFFF).copy(alpha = 0.30f + glassTint * 0.44f)
    val glassFillBottom: Color
        get() = if (isDark) Color(0xFF1F2128).copy(alpha = 0.20f + glassTint * 0.40f)
        else Color(0xFFEFF3F9).copy(alpha = 0.14f + glassTint * 0.42f)
    val glassSelectedCapsule: Color
        get() = if (isDark) Color(0xFF111318).copy(alpha = 0.55f + glassTint * 0.30f)
        else Color(0xFFFFFFFF).copy(alpha = 0.72f + glassTint * 0.22f)
    val glassBorderHighlight: Color
        get() = if (isDark) Color.White.copy(alpha = 0.30f - glassTint * 0.08f) else Color.White.copy(alpha = 0.88f)
    val glassBorderShadow: Color
        get() = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFF6C7A99).copy(alpha = 0.16f)
}

val DarkIosPalette = IosPalette(
    isDark = true,
    background = Color(0xFF000000),
    surface = Color(0xFF1C1D22),
    surfaceElevated = Color(0xFF2B2D34),
    blue = Color(0xFF0A84FF),
    green = Color(0xFF30D158),
    red = Color(0xFFFF453A),
    amber = Color(0xFFFF9F0A),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFF98989F),
    separator = Color(0xFF38383E),
    switchOffTrack = Color(0xFF39393D)
)

val LightIosPalette = IosPalette(
    isDark = false,
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF2F2F7),
    surfaceElevated = Color(0xFFE9EDF4),
    blue = Color(0xFF007AFF),
    green = Color(0xFF34C759),
    red = Color(0xFFFF3B30),
    amber = Color(0xFFFF9500),
    textPrimary = Color(0xFF000000),
    textSecondary = Color(0xFF6E6E73),
    separator = Color(0xFFD8D8DE),
    switchOffTrack = Color(0xFFE5E5EA)
)

val LocalIosPalette = staticCompositionLocalOf { DarkIosPalette }

// Creating Brush/shader objects on every draw during scrolling was a top jank
// source (same fix as the Dialer). Identical gradients are created once and reused.
private val brushCache = object : LinkedHashMap<String, Brush>(48, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Brush>): Boolean = size > 48
}
private fun cachedBrush(key: String, create: () -> Brush): Brush =
    synchronized(brushCache) { brushCache[key] ?: create().also { brushCache[key] = it } }

/** iOS 27 Liquid Glass: refractive gradient fill + specular rim. */
fun Modifier.liquidGlass(
    shape: Shape,
    palette: IosPalette,
    elevated: Boolean = false,
    tintColor: Color? = null,
    borderWidth: Dp = 1.dp,
    pressed: Boolean = false
): Modifier {
    val boost = if (pressed) 0.14f else 0f
    val top = if (tintColor != null) tintColor.copy(alpha = (0.30f + palette.glassTint * 0.35f + boost).coerceIn(0.16f, 0.92f))
        else palette.glassFillTop.copy(alpha = (palette.glassFillTop.alpha + boost).coerceAtMost(0.95f))
    val bottom = if (tintColor != null) tintColor.copy(alpha = (0.18f + palette.glassTint * 0.30f + boost * 0.7f).coerceIn(0.10f, 0.84f))
        else palette.glassFillBottom.copy(alpha = (palette.glassFillBottom.alpha + boost * 0.6f).coerceAtMost(0.95f))
    val fill = cachedBrush("f:" + top.hashCode() + ":" + bottom.hashCode()) { Brush.linearGradient(listOf(top, bottom)) }
    val hi = if (pressed) Color.White.copy(alpha = (palette.glassBorderHighlight.alpha + 0.25f).coerceAtMost(0.96f))
        else palette.glassBorderHighlight
    val rim = cachedBrush("r:" + hi.hashCode() + ":" + palette.glassBorderShadow.hashCode()) {
        Brush.linearGradient(listOf(hi, palette.glassBorderShadow, hi.copy(alpha = hi.alpha * 0.48f)))
    }
    val withShadow = if (elevated) this.shadow(
        elevation = if (palette.isDark) 14.dp else 10.dp, shape = shape,
        ambientColor = Color.Black.copy(alpha = if (palette.isDark) 0.55f else 0.16f),
        spotColor = Color.Black.copy(alpha = if (palette.isDark) 0.60f else 0.18f)
    ) else this
    return withShadow.clip(shape).background(fill).border(borderWidth, rim, shape)
        .drawBehind {
            // specular sheen along the top edge (Liquid Glass light catch), cached by height + mode
            val sheenKey = "s:" + size.height.toInt() + ":" + if (palette.isDark) 1 else 0
            val sheen = cachedBrush(sheenKey) {
                Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = if (palette.isDark) 0.16f else 0.45f), Color.Transparent),
                    startY = 0f, endY = size.height * 0.45f
                )
            }
            drawRect(brush = sheen, size = androidx.compose.ui.geometry.Size(size.width, size.height * 0.45f))
        }
}

@Composable
fun LiquidGlassAmbientBackground(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalIosPalette.current
    Box(
        modifier = (if (hazeState != null) modifier.hazeSource(hazeState) else modifier)
            .background(palette.background).drawBehind {
            // subtle colour glows so translucent glass has something to refract
            val topGlow = if (palette.isDark) Color(0xFF1F4A8A).copy(alpha = 0.45f) else Color(0xFFA9CCFF).copy(alpha = 0.55f)
            val bottomGlow = palette.blue.copy(alpha = if (palette.isDark) 0.28f else 0.22f)
            val sizeKey = size.width.toInt().toString() + "x" + size.height.toInt() + if (palette.isDark) "d" else "l"
            drawCircle(
                brush = cachedBrush("a0:" + sizeKey) {
                    Brush.radialGradient(listOf(topGlow, Color.Transparent), Offset(size.width * 0.2f, size.height * 0.05f), size.width * 0.95f)
                },
                radius = size.width * 0.95f, center = Offset(size.width * 0.2f, size.height * 0.05f)
            )
            drawCircle(
                brush = cachedBrush("a1:" + sizeKey) {
                    Brush.radialGradient(listOf(bottomGlow, Color.Transparent), Offset(size.width * 0.9f, size.height * 0.95f), size.width * 0.85f)
                },
                radius = size.width * 0.85f, center = Offset(size.width * 0.9f, size.height * 0.95f)
            )
        },
        content = content
    )
}

@Stable
class GlassPressState internal constructor(val source: MutableInteractionSource) {
    var pressed by mutableStateOf(false)
}

@Composable
fun rememberGlassPress(source: MutableInteractionSource = remember { MutableInteractionSource() }): GlassPressState {
    val s = remember(source) { GlassPressState(source) }
    val p by source.collectIsPressedAsState()
    s.pressed = p
    return s
}

@Composable
fun LiquidGlassCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    tintColor: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalIosPalette.current
    val press = rememberGlassPress()
    val scale by animateFloatAsState(if (press.pressed) 0.90f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "gcb")
    Box(
        modifier = modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale }
            .liquidGlass(CircleShape, palette, elevated = true, tintColor = tintColor, pressed = press.pressed)
            .clickable(interactionSource = press.source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center, content = content
    )
}

@Composable
fun LiquidGlassPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
    tintColor: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalIosPalette.current
    val press = rememberGlassPress()
    val scale by animateFloatAsState(if (press.pressed) 0.94f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "gpb")
    Box(
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .liquidGlass(RoundedCornerShape(50), palette, elevated = true, tintColor = tintColor, pressed = press.pressed)
            .clickable(interactionSource = press.source, indication = null, onClick = onClick)
            .padding(contentPadding),
        contentAlignment = Alignment.Center, content = content
    )
}

@Composable
fun GaneshGalleryTheme(appearanceMode: String, glassTint: Float = 0.5f, content: @Composable () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val useDark = when (appearanceMode) { "Light" -> false; "Dark" -> true; else -> systemDark }
    var palette = (if (useDark) DarkIosPalette else LightIosPalette).copy(glassTint = glassTint.coerceIn(0f, 1f))
    val dynamic = appearanceMode == "Dynamic" && android.os.Build.VERSION.SDK_INT >= 31
    val scheme = if (dynamic) {
        val dyn = if (useDark) androidx.compose.material3.dynamicDarkColorScheme(ctx)
        else androidx.compose.material3.dynamicLightColorScheme(ctx)
        // Monet: drive the custom palette accents from the wallpaper-based scheme
        palette = palette.copy(blue = dyn.primary, green = dyn.tertiary, red = dyn.error)
        dyn
    } else if (useDark) darkColorScheme(
        primary = palette.blue, background = palette.background, surface = palette.surface,
        onPrimary = Color.White, onBackground = palette.textPrimary, onSurface = palette.textPrimary, error = palette.red
    ) else lightColorScheme(
        primary = palette.blue, background = palette.background, surface = palette.surface,
        onPrimary = Color.White, onBackground = palette.textPrimary, onSurface = palette.textPrimary, error = palette.red
    )
    CompositionLocalProvider(LocalIosPalette provides palette) { MaterialTheme(colorScheme = scheme, content = content) }
}
