package com.example.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared backdrop holder storing the recorded background [GraphicsLayer] so every
 * Liquid Glass component samples, blurs, and refracts what lies directly behind it.
 */
class LiquidGlassBackdropState(
    val layer: GraphicsLayer,
)

val LocalLiquidGlassBackdrop = staticCompositionLocalOf<LiquidGlassBackdropState?> { null }

/**
 * AGSL shader implementing iOS 26 Liquid Glass optics on Android 13+ (API 33+):
 * 1. Signed Distance Field (SDF) of a rounded rectangle
 * 2. Edge-concentrated lens refraction along the outward SDF normal
 * 3. Subtle chromatic dispersion at the curved glass bevel
 * 4. Luminous monochrome vibrancy lift inside the glass body
 */
private const val LIQUID_GLASS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float thickness;
uniform float strength;
uniform float dispersion;
uniform float vibrancy;

float sdRoundRect(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    float2 safeSize = max(size, float2(2.0, 2.0));
    float2 halfSize = safeSize * 0.5;
    float r = min(radius, min(halfSize.x, halfSize.y) - 1.0);
    float2 p = coord - halfSize;

    float d = -sdRoundRect(p, halfSize, r);
    float safeThick = max(thickness, 1.0);
    float t = clamp(1.0 - d / safeThick, 0.0, 1.0);
    float curve = t * t * (3.0 - 2.0 * t);

    float2 e = float2(1.0, 0.0);
    float2 grad = float2(
        sdRoundRect(p + e.xy, halfSize, r) - sdRoundRect(p - e.xy, halfSize, r),
        sdRoundRect(p + e.yx, halfSize, r) - sdRoundRect(p - e.yx, halfSize, r)
    );
    float gradLen = length(grad);
    float2 n = gradLen > 0.0001 ? (grad / gradLen) : float2(0.0, 0.0);

    float2 offset = n * curve * strength;

    float2 cR = clamp(coord - offset * (1.0 - dispersion), float2(0.0), safeSize - 1.0);
    float2 cG = clamp(coord - offset, float2(0.0), safeSize - 1.0);
    float2 cB = clamp(coord - offset * (1.0 + dispersion), float2(0.0), safeSize - 1.0);

    half rCol = content.eval(cR).r;
    half gCol = content.eval(cG).g;
    half bCol = content.eval(cB).b;

    half3 rgb = half3(rCol, gCol, bCol);
    // Subtle luminous vibrancy lift + crisp bevel highlight near outer glass rim
    rgb = clamp(rgb * (1.0 + vibrancy * 0.08) + half3(vibrancy * 0.04 + curve * 0.06), 0.0, 1.0);
    return half4(rgb, 1.0);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createLiquidGlassRenderEffect(
    widthPx: Float,
    heightPx: Float,
    radiusPx: Float,
    blurPx: Float,
    refractionHeightPx: Float,
    refractionAmountPx: Float,
    dispersion: Float,
): RenderEffect {
    val shader = RuntimeShader(LIQUID_GLASS_AGSL).apply {
        setFloatUniform("size", widthPx.coerceAtLeast(2f), heightPx.coerceAtLeast(2f))
        setFloatUniform("radius", radiusPx)
        setFloatUniform("thickness", refractionHeightPx)
        setFloatUniform("strength", refractionAmountPx)
        setFloatUniform("dispersion", dispersion)
        setFloatUniform("vibrancy", 1.0f)
    }
    val lensEffect = RenderEffect.createRuntimeShaderEffect(shader, "content")
    if (blurPx <= 0.5f) return lensEffect
    val blurEffect = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
    return RenderEffect.createChainEffect(lensEffect, blurEffect)
}

/**
 * Root container that renders a rich white-gray architectural monochrome backdrop into a shared
 * [GraphicsLayer] so every glass card, pill, and button visibly refracts light and shapes behind it.
 */
@Composable
fun LiquidGlassScaffoldBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val backdropLayer = rememberGraphicsLayer()
    val backdropState = remember(backdropLayer) { LiquidGlassBackdropState(backdropLayer) }

    CompositionLocalProvider(LocalLiquidGlassBackdrop provides backdropState) {
        Box(modifier = modifier.fillMaxSize()) {
            // Recorded monochrome sculpted backdrop layer (gives Liquid Glass rich edges to refract)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        backdropLayer.record {
                            this@drawWithContent.drawContent()
                        }
                        drawLayer(backdropLayer)
                    },
            ) {
                MonochromeSculptedWallpaper()
            }

            // Foreground interactive Liquid Glass UI
            content()
        }
    }
}

/**
 * Pure monochrome white-silver-graphite sculpted wallpaper with soft metallic spheres,
 * architectural diagonal light bands, and crisp precision dot matrix so edge lens refraction
 * is immediately visible across every Liquid Glass surface.
 */
@Composable
private fun MonochromeSculptedWallpaper() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // Base luminous alabaster-to-silver vertical wash
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFFF6F7F9),
                    Color(0xFFE7E9EE),
                    Color(0xFFDDE0E7),
                    Color(0xFFF1F3F6),
                ),
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ),
        )

        // Large soft graphite-silver sphere top-right (strong refractive contrast under top glass cards)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF9EA4B0).copy(alpha = 0.55f),
                    Color(0xFFC2C7D1).copy(alpha = 0.28f),
                    Color.Transparent,
                ),
                center = Offset(w * 0.88f, h * 0.14f),
                radius = w * 0.65f,
            ),
            radius = w * 0.65f,
            center = Offset(w * 0.88f, h * 0.14f),
        )

        // Deep silver-slate contour orb mid-left
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF7B8290).copy(alpha = 0.42f),
                    Color(0xFFB5BBC6).copy(alpha = 0.18f),
                    Color.Transparent,
                ),
                center = Offset(w * 0.10f, h * 0.46f),
                radius = w * 0.60f,
            ),
            radius = w * 0.60f,
            center = Offset(w * 0.10f, h * 0.46f),
        )

        // Architectural crisp ring arcs that visibly bend when passing under glass card bevels
        drawCircle(
            color = Color(0xFF8C93A2).copy(alpha = 0.24f),
            radius = w * 0.42f,
            center = Offset(w * 0.85f, h * 0.16f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.72f),
            radius = w * 0.30f,
            center = Offset(w * 0.16f, h * 0.50f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()),
        )

        // Lower-right sculptural slate glow behind the primary CTA & console
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF8B92A0).copy(alpha = 0.48f),
                    Color(0xFFC6CBD4).copy(alpha = 0.22f),
                    Color.Transparent,
                ),
                center = Offset(w * 0.82f, h * 0.84f),
                radius = w * 0.68f,
            ),
            radius = w * 0.68f,
            center = Offset(w * 0.82f, h * 0.84f),
        )

        // Diagonal subtle architectural ribbon stripes for unmistakable edge-lens distortion
        val stripeBrush = Brush.linearGradient(
            colors = listOf(
                Color.Transparent,
                Color(0xFF6B7280).copy(alpha = 0.10f),
                Color.White.copy(alpha = 0.45f),
                Color.Transparent,
            ),
            start = Offset(0f, h * 0.22f),
            end = Offset(w, h * 0.62f),
        )
        drawRect(brush = stripeBrush)

        // Subtle architectural micro-dot grid (tiny crisp dots make lens bending pop on close inspection)
        val step = 28.dp.toPx()
        val dotRadius = 1.1.dp.toPx()
        val dotColor = Color(0xFF5A6170).copy(alpha = 0.14f)
        var y = step * 0.5f
        while (y < h) {
            var x = step * 0.5f
            while (x < w) {
                drawCircle(color = dotColor, radius = dotRadius, center = Offset(x, y))
                x += step
            }
            y += step
        }
    }
}

enum class LiquidGlassTone {
    /** Crystal bright white-silver glass for main cards & panels */
    LIGHT,

    /** Slightly denser frosted silver glass for nested cards & selected states */
    ELEVATED,

    /** High-contrast smoked dark-graphite liquid glass for primary buttons & active badges */
    DARK,
}

/**
 * Reusable iOS 26 Liquid Glass container with all 7 optical layers:
 * 1. Real backdrop sampling via [LocalLiquidGlassBackdrop]
 * 2. Light 4-6dp blur (keeps refraction sharp)
 * 3. AGSL SDF edge lens refraction (API 33+)
 * 4. Subtle chromatic bevel dispersion (API 33+)
 * 5. Monochrome vibrancy lift
 * 6. Specular top-left -> bottom-right contour border highlight
 * 7. Soft low-opacity ambient drop shadow
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    tone: LiquidGlassTone = LiquidGlassTone.LIGHT,
    blurRadius: Dp = 5.dp,
    refractionHeight: Dp = 16.dp,
    refractionAmount: Dp = 26.dp,
    shadowElevation: Dp = 12.dp,
    isHighlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val backdropState = LocalLiquidGlassBackdrop.current
    val density = LocalDensity.current
    val shape = RoundedCornerShape(cornerRadius)
    val lensLayer = rememberGraphicsLayer()
    var boundsInRoot by remember { mutableStateOf(Rect.Zero) }

    val cornerPx = with(density) { cornerRadius.toPx() }
    val blurPx = with(density) { blurRadius.toPx() }
    val refractHeightPx = with(density) { refractionHeight.toPx() }
    val refractAmountPx = with(density) { refractionAmount.toPx() }

    val surfaceTintBrush = when (tone) {
        LiquidGlassTone.LIGHT -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = if (isHighlighted) 0.72f else 0.56f),
                Color(0xFFF3F5F8).copy(alpha = if (isHighlighted) 0.52f else 0.36f),
                Color.White.copy(alpha = if (isHighlighted) 0.62f else 0.44f),
            ),
            start = Offset.Zero,
            end = Offset.Infinite,
        )

        LiquidGlassTone.ELEVATED -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = if (isHighlighted) 0.80f else 0.64f),
                Color(0xFFEAECEF).copy(alpha = if (isHighlighted) 0.62f else 0.46f),
                Color.White.copy(alpha = 0.56f),
            ),
            start = Offset.Zero,
            end = Offset.Infinite,
        )

        LiquidGlassTone.DARK -> Brush.linearGradient(
            colors = listOf(
                Color(0xFF1F232A).copy(alpha = if (enabled) 0.86f else 0.42f),
                Color(0xFF111318).copy(alpha = if (enabled) 0.90f else 0.46f),
                Color(0xFF262B34).copy(alpha = if (enabled) 0.82f else 0.40f),
            ),
            start = Offset.Zero,
            end = Offset.Infinite,
        )
    }

    val borderBrush = when {
        tone == LiquidGlassTone.DARK -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.45f),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.24f),
            ),
            start = Offset.Zero,
            end = Offset.Infinite,
        )

        isHighlighted -> Brush.linearGradient(
            colors = listOf(
                Color(0xFF1A1D24).copy(alpha = 0.65f),
                Color(0xFF6B7280).copy(alpha = 0.25f),
                Color(0xFF1A1D24).copy(alpha = 0.45f),
            ),
            start = Offset.Zero,
            end = Offset.Infinite,
        )

        else -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.96f),
                Color.White.copy(alpha = 0.22f),
                Color(0xFFB8BFC9).copy(alpha = 0.48f),
            ),
            start = Offset.Zero,
            end = Offset.Infinite,
        )
    }

    val clickableModifier = if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = ripple(
                color = if (tone == LiquidGlassTone.DARK) Color.White else Color(0xFF1A1D24),
            ),
            enabled = enabled,
            onClick = onClick,
        )
    } else {
        Modifier
    }

    val cachedShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            RuntimeShader(LIQUID_GLASS_AGSL)
        } else {
            null
        }
    }
    var lastEffectWidth by remember { mutableStateOf(-1f) }
    var lastEffectHeight by remember { mutableStateOf(-1f) }
    var cachedComposeEffect by remember { mutableStateOf<androidx.compose.ui.graphics.RenderEffect?>(null) }

    Box(
        modifier = modifier
            .shadow(
                elevation = shadowElevation,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.14f),
                spotColor = Color.Black.copy(alpha = 0.18f),
            )
            .clip(shape)
            .onGloballyPositioned { coords ->
                boundsInRoot = coords.boundsInRoot()
            }
            .drawWithContent {
                // Draw refracted/blurred slice of the shared background layer behind this glass element
                if (backdropState != null && size.width > 2f && size.height > 2f) {
                    if (size.width != lastEffectWidth || size.height != lastEffectHeight) {
                        lastEffectWidth = size.width
                        lastEffectHeight = size.height
                        cachedComposeEffect = when {
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cachedShader != null -> {
                                cachedShader.setFloatUniform("size", size.width, size.height)
                                cachedShader.setFloatUniform("radius", cornerPx)
                                cachedShader.setFloatUniform("thickness", refractHeightPx)
                                cachedShader.setFloatUniform("strength", refractAmountPx)
                                cachedShader.setFloatUniform("dispersion", 0.12f)
                                cachedShader.setFloatUniform("vibrancy", 1.0f)
                                val lensEffect = RenderEffect.createRuntimeShaderEffect(cachedShader, "content")
                                val chained = if (blurPx > 0.5f) {
                                    val blurEffect = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                                    RenderEffect.createChainEffect(lensEffect, blurEffect)
                                } else {
                                    lensEffect
                                }
                                chained.asComposeRenderEffect()
                            }

                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                                RenderEffect.createBlurEffect(
                                    blurPx.coerceAtLeast(1f),
                                    blurPx.coerceAtLeast(1f),
                                    Shader.TileMode.CLAMP,
                                ).asComposeRenderEffect()
                            }

                            else -> null
                        }
                    }
                    lensLayer.renderEffect = cachedComposeEffect
                    lensLayer.record {
                        translate(left = -boundsInRoot.left, top = -boundsInRoot.top) {
                            drawLayer(backdropState.layer)
                        }
                    }
                    drawLayer(lensLayer)
                }

                // Translucent glass surface glaze & inner specular top highlight
                drawRect(brush = surfaceTintBrush)
                if (tone != LiquidGlassTone.DARK) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.36f),
                                Color.Transparent,
                            ),
                            startY = 0f,
                            endY = size.height * 0.38f,
                        ),
                    )
                }

                // Foreground content
                drawContent()
            }
            .border(
                width = if (isHighlighted) 1.5.dp else 1.dp,
                brush = borderBrush,
                shape = shape,
            )
            .then(clickableModifier),
        contentAlignment = contentAlignment,
        content = content,
    )
}
