package com.github.leaf.hyperportal.bigbang

import com.github.leaf.hyperportal.util.PortalLog as Log

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.view.View
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.LocalActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

private val OverlayBottomBarContentOffset = (-2).dp

@Composable
internal fun OverlayScene(
    scrimColor: Color,
    onDismiss: (() -> Unit)?,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        val dismissModifier = if (onDismiss != null) {
            Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
        } else {
            Modifier
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimColor)
                .then(dismissModifier),
        )
        content()
    }
}

@Composable
internal fun FloatingPanel(
    width: Dp,
    height: Dp,
    fillMax: Boolean = false,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    cornerRadius: Dp = 22.dp,
    backdropBlurRadius: Dp = 0.dp,
    backgroundColor: Color,
    fallbackBackgroundColor: Color = backgroundColor,
    backgroundBrush: Brush? = null,
    fallbackBackgroundBrush: Brush? = null,
    borderColor: Color = Color.Transparent,
    borderWidth: Dp = 1.dp,
    innerTopHighlightColor: Color = Color.Transparent,
    innerTopHighlightWidth: Dp = 1.5.dp,
    innerBottomHighlightColor: Color = Color.Transparent,
    innerBottomHighlightWidth: Dp = 1.dp,
    shadowColor: Color? = null,
    // ── 柔光玻璃层 ──────────────────────────────────────────────
    /** 左上暖色渗光，颜色来自底图的暖调，给玻璃"吸色"的观感。 */
    warmGlowColor: Color = Color.Transparent,
    /** 右下冷色反光，制造玻璃厚度。 */
    coolGlowColor: Color = Color.Transparent,
    /** 左上→右下斜向高光，是"玻璃"最核心的一笔。 */
    sheenColor: Color = Color.Transparent,
    /** 磨砂颗粒强度 0..1，消除塑料感。 */
    grainAlpha: Float = 0f,
    content: @Composable BoxScope.() -> Unit,
) {
    var blurActive by remember { mutableStateOf(false) }
    Box(
        modifier = if (fillMax) {
            modifier.fillMaxSize()
        } else {
            modifier
                .requiredWidth(width)
                .requiredHeight(height)
        },
        contentAlignment = Alignment.Center,
    ) {
        if (shadowColor != null) {
            PanelShadow(
                shape = shape,
                shadowColor = shadowColor,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = shape,
            color = Color.Transparent,
            border = androidx.compose.foundation.BorderStroke(borderWidth, borderColor),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (backdropBlurRadius > 0.dp) {
                    LocalWindowBlurBackdrop(
                        blurRadius = backdropBlurRadius,
                        cornerRadius = cornerRadius,
                        onBlurAvailable = { blurActive = it },
                    )
                }
                val activeBrush = if (blurActive) backgroundBrush else (fallbackBackgroundBrush ?: backgroundBrush)
                val activeColor = if (blurActive) backgroundColor else fallbackBackgroundColor
                val fillModifier = if (activeBrush != null) {
                    Modifier.background(activeBrush)
                } else {
                    Modifier.background(activeColor)
                }
                // 磨砂颗粒：64×64 噪声位图平铺，只叠在玻璃内部
                val grainPaint = remember(grainAlpha) {
                    if (grainAlpha <= 0f) {
                        null
                    } else {
                        val edge = 64
                        val pixels = IntArray(edge * edge)
                        val random = java.util.Random(7L)
                        for (i in pixels.indices) {
                            val v = 118 + random.nextInt(20)
                            pixels[i] = android.graphics.Color.argb(255, v, v, v)
                        }
                        val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
                        bitmap.setPixels(pixels, 0, edge, 0, 0, edge, edge)
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = android.graphics.BitmapShader(
                                bitmap,
                                android.graphics.Shader.TileMode.REPEAT,
                                android.graphics.Shader.TileMode.REPEAT,
                            )
                            alpha = (grainAlpha.coerceIn(0f, 1f) * 255).toInt()
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(fillModifier)
                        .drawBehind {
                            // 暖色渗光（左上）
                            if (warmGlowColor != Color.Transparent) {
                                drawRect(
                                    Brush.radialGradient(
                                        colors = listOf(warmGlowColor, Color.Transparent),
                                        center = Offset(size.width * 0.16f, size.height * 0.05f),
                                        radius = min(size.width, size.height) * 0.66f,
                                    ),
                                )
                            }
                            // 冷色反光（右下）
                            if (coolGlowColor != Color.Transparent) {
                                drawRect(
                                    Brush.radialGradient(
                                        colors = listOf(Color.Transparent, coolGlowColor),
                                        center = Offset(size.width * 0.86f, size.height * 0.84f),
                                        radius = min(size.width, size.height) * 0.80f,
                                    ),
                                )
                            }
                            // 斜向高光
                            if (sheenColor != Color.Transparent) {
                                drawRect(
                                    Brush.linearGradient(
                                        colors = listOf(sheenColor, Color.Transparent),
                                        start = Offset.Zero,
                                        end = Offset(size.width * 0.66f, size.height * 0.58f),
                                    ),
                                )
                            }
                            // 磨砂颗粒（画在内容之下）
                            grainPaint?.let { paint ->
                                drawIntoCanvas { canvas ->
                                    canvas.nativeCanvas.drawRect(
                                        0f, 0f, size.width, size.height, paint,
                                    )
                                }
                            }
                            if (innerTopHighlightColor != Color.Transparent) {
                                val stroke = innerTopHighlightWidth.toPx()
                                drawLine(
                                    color = innerTopHighlightColor,
                                    start = Offset(0f, stroke * 0.5f),
                                    end = Offset(size.width, stroke * 0.5f),
                                    strokeWidth = stroke,
                                )
                            }
                            if (innerBottomHighlightColor != Color.Transparent) {
                                val stroke = innerBottomHighlightWidth.toPx()
                                drawLine(
                                    color = innerBottomHighlightColor,
                                    start = Offset(0f, size.height - stroke * 0.5f),
                                    end = Offset(size.width, size.height - stroke * 0.5f),
                                    strokeWidth = stroke,
                                )
                            }
                        },
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun LocalWindowBlurBackdrop(
    blurRadius: Dp,
    cornerRadius: Dp,
    onBlurAvailable: (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val blurRadiusPx = with(density) { blurRadius.toPx().roundToInt().coerceAtLeast(0) }
    val cornerRadiusPx = with(density) { cornerRadius.toPx().coerceAtLeast(0f) }
    val latestBlurPx by rememberUpdatedState(blurRadiusPx)
    val latestCornerPx by rememberUpdatedState(cornerRadiusPx)
    val latestOnBlur by rememberUpdatedState(onBlurAvailable)

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            View(context).apply {
                clipToOutline = true
                addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        v.post {
                            if (v.isAttachedToWindow) {
                                LocalWindowBlur.installBackdrop(
                                    view = v,
                                    blurRadiusPx = latestBlurPx,
                                    cornerRadiusPx = latestCornerPx,
                                    onResult = latestOnBlur,
                                )
                            }
                        }
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                        LocalWindowBlur.clear(v)
                        latestOnBlur(false)
                    }
                })
            }
        },
        update = { view ->
            if (view.isAttachedToWindow) {
                LocalWindowBlur.installBackdrop(
                    view = view,
                    blurRadiusPx = blurRadiusPx,
                    cornerRadiusPx = cornerRadiusPx,
                    onResult = onBlurAvailable,
                )
            }
        },
    )
}

internal data class OverlayPanelMetrics(
    val width: Dp,
    val height: Dp,
    val offsetY: Dp,
    val cornerRadius: Dp,
    val multiWindow: Boolean,
    val fullScreen: Boolean,
    val topSystemInset: Dp,
    val bottomSystemInset: Dp,
    val leftSystemInset: Dp,
    val rightSystemInset: Dp,
)

@Composable
internal fun rememberOverlayPanelMetrics(forceFullscreen: Boolean = false): OverlayPanelMetrics {
    val configuration = LocalConfiguration.current
    val activity = LocalActivity.current
    val view = LocalView.current
    val density = LocalDensity.current
    val screenWidth = configuration.screenWidthDp.dp
    val screenHeight = configuration.screenHeightDp.dp
    val inMultiWindow = activity?.isInMultiWindowMode == true
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val fullScreen = forceFullscreen || inMultiWindow || landscape
    val systemBarsInsets = ViewCompat.getRootWindowInsets(view)
        ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
    val topSystemInset = if (fullScreen) {
        with(density) { ((systemBarsInsets?.top ?: 0) * 3 / 4).toDp() }
    } else {
        0.dp
    }
    val bottomSystemInset = if (fullScreen && landscape) {
        with(density) { (systemBarsInsets?.bottom ?: 0).toDp() / 3 }
    } else if (fullScreen) {
        with(density) { (systemBarsInsets?.bottom ?: 0).toDp() }
    } else {
        0.dp
    }
    val leftSystemInset = if (fullScreen) {
        with(density) { (systemBarsInsets?.left ?: 0).toDp() }
    } else {
        0.dp
    }
    val rightSystemInset = if (fullScreen) {
        with(density) { (systemBarsInsets?.right ?: 0).toDp() }
    } else {
        0.dp
    }
    val topInset = if (fullScreen) 0.dp else 72.dp
    val bottomInset = if (fullScreen) 0.dp else 56.dp
    return OverlayPanelMetrics(
        width = screenWidth,
        height = screenHeight - topInset - bottomInset,
        offsetY = if (fullScreen) 0.dp else 10.dp,
        cornerRadius = if (fullScreen) 0.dp else 30.dp,
        multiWindow = inMultiWindow,
        fullScreen = fullScreen,
        topSystemInset = topSystemInset,
        bottomSystemInset = bottomSystemInset,
        leftSystemInset = leftSystemInset,
        rightSystemInset = rightSystemInset,
    )
}

@Composable
internal fun ApplyOverlaySystemBars(
    statusBarColor: Color,
    navigationBarColor: Color,
    darkIcons: Boolean,
) {
    val activity = LocalActivity.current
    val view = LocalView.current
    SideEffect {
        val window = activity?.window ?: return@SideEffect
        window.statusBarColor = statusBarColor.toArgb()
        window.navigationBarColor = navigationBarColor.toArgb()
        val controller = WindowInsetsControllerCompat(window, view)
        controller.isAppearanceLightStatusBars = darkIcons
        controller.isAppearanceLightNavigationBars = darkIcons
    }
}

internal fun BoxScope.overlayPanelPlacement(
    metrics: OverlayPanelMetrics,
): Modifier {
    return Modifier
        .align(Alignment.Center)
        .offset(y = metrics.offsetY)
}

@Composable
internal fun OverlayPanelScaffold(
    topBar: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        topBar()
        content(Modifier.weight(1f).fillMaxWidth())
        bottomBar()
    }
}

@Composable
internal fun OverlayHeaderBar(
    backgroundColor: Color,
    topInset: Dp = 0.dp,
    leftInset: Dp = 0.dp,
    rightInset: Dp = 0.dp,
    dividerColor: Color? = null,
    leading: @Composable RowScope.() -> Unit,
    center: @Composable BoxScope.() -> Unit,
    trailing: @Composable RowScope.() -> Unit,
) {
    val resolvedDividerColor = dividerColor ?: Color(0xFF8CA5C0).copy(alpha = 0.18f)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp + topInset)
                .background(backgroundColor)
                .absolutePadding(
                    left = 14.dp + leftInset,
                    top = topInset,
                    right = 14.dp + rightInset,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = leading,
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
                content = center,
            )
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                content = trailing,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(resolvedDividerColor),
        )
    }
}

@Composable
internal fun OverlayBottomBar(
    backgroundColor: Color,
    bottomInset: Dp = 0.dp,
    leftInset: Dp = 0.dp,
    rightInset: Dp = 0.dp,
    dividerColor: Color? = null,
    leading: @Composable BoxScope.() -> Unit = {},
    center: @Composable BoxScope.() -> Unit = {},
    trailing: @Composable BoxScope.() -> Unit = {},
) {
    val resolvedDividerColor = dividerColor ?: Color(0xFF8CA5C0).copy(alpha = 0.18f)
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(resolvedDividerColor),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp + bottomInset)
                .background(backgroundColor)
                .absolutePadding(
                    left = 16.dp + leftInset,
                    right = 16.dp + rightInset,
                    bottom = bottomInset,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .requiredWidth(72.dp)
                    .offset(y = OverlayBottomBarContentOffset),
                contentAlignment = Alignment.CenterStart,
                content = leading,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .offset(y = OverlayBottomBarContentOffset),
                contentAlignment = Alignment.Center,
                content = center,
            )
            Box(
                modifier = Modifier
                    .requiredWidth(72.dp)
                    .offset(y = OverlayBottomBarContentOffset),
                contentAlignment = Alignment.CenterEnd,
                content = trailing,
            )
        }
    }
}

@Composable
internal fun OverlayIconAction(
    iconRes: Int,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
    contentDescription: String,
) {
    Box(
        modifier = Modifier
            .requiredWidth(36.dp)
            .requiredHeight(36.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { context ->
                ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                }
            },
            update = { view ->
                view.setImageResource(iconRes)
                view.contentDescription = contentDescription
                view.setColorFilter(tint.toArgb())
            },
        )
    }
}

@Composable
internal fun OverlayIconAction(
    imageVector: ImageVector,
    tint: Color,
    enabled: Boolean = true,
    active: Boolean = false,
    onClick: () -> Unit,
    contentDescription: String,
) {
    val pillBg = if (active) Color(0x2E4A92F4) else Color.White.copy(alpha = 0.68f)
    val pillBorder = if (active) Color(0x994A92F4) else Color.White.copy(alpha = 0.95f)
    val effectiveTint = if (active) Color(0xFF2B6DE0) else tint
    Box(
        modifier = Modifier
            .requiredWidth(36.dp)
            .requiredHeight(36.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.72f }
            .clip(CircleShape)
            .background(pillBg)
            .border(1.dp, pillBorder, CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            tint = effectiveTint,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun PanelShadow(
    shape: Shape,
    shadowColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.drawWithCache {
            val blurPx = 12.dp.toPx()
            val offsetYPx = 4.dp.toPx()
            val padding = ceil(blurPx * 2f + offsetYPx).toInt()
            val bitmapWidth = ceil(size.width + padding * 2f).toInt().coerceAtLeast(1)
            val bitmapHeight = ceil(size.height + padding * 2f).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val shadowPath = shape.createOutlinePath(Size(size.width, size.height), layoutDirection, this)
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = shadowColor.toArgb()
                style = Paint.Style.FILL
                setShadowLayer(blurPx, 0f, offsetYPx, shadowColor.toArgb())
            }
            val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            }

            canvas.save()
            canvas.translate(padding.toFloat(), padding.toFloat())
            canvas.drawPath(shadowPath.asAndroidPath(), shadowPaint)
            canvas.drawPath(shadowPath.asAndroidPath(), clearPaint)
            canvas.restore()

            onDrawWithContent {
                drawIntoCanvas { target ->
                    target.nativeCanvas.drawBitmap(bitmap, -padding.toFloat(), -padding.toFloat(), null)
                }
                drawContent()
            }
        },
    )
}

private fun Shape.createOutlinePath(
    size: Size,
    layoutDirection: androidx.compose.ui.unit.LayoutDirection,
    density: androidx.compose.ui.unit.Density,
): Path {
    return when (val outline = createOutline(size, layoutDirection, density)) {
        is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
        is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
        is Outline.Generic -> outline.path
    }
}
