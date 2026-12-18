package com.personal.healthbridge

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.round

// A static wash is enough behind the cards. Only the small floating dock blurs live content.
@Composable
internal fun Modifier.bridgeBackground(): Modifier {
    val palette = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val mint = palette.primary.copy(if (dark) .21f else .19f)
    val blue = Color(0xff639ffc).copy(if (dark) .16f else .18f)
    return drawWithCache {
        val radius = size.minDimension * 1.12f
        val glow = Brush.radialGradient(listOf(mint, mint.copy(alpha = 0f)),
            Offset(size.width * .08f, size.height * .08f), radius)
        val pool = Brush.radialGradient(listOf(blue, blue.copy(alpha = 0f)),
            Offset(size.width, size.height * .55f), radius)
        onDrawBehind {
            drawRect(palette.background)
            drawRect(glow)
            drawRect(pool)
        }
    }
}

@Composable
private fun rim(dark: Boolean, bright: Boolean = false): Brush {
    val white = Color.White
    val edge = MaterialTheme.colorScheme.primary
    return remember(edge, dark, bright) {
        Brush.linearGradient(
            0f to white.copy(if (!dark) .98f else if (bright) .58f else .27f),
            .34f to white.copy(if (dark) .07f else .48f),
            .68f to edge.copy(if (bright) .24f else .10f),
            1f to white.copy(if (dark) .22f else .88f)
        )
    }
}

@Composable
internal fun Modifier.glassPanel(featured: Boolean = false): Modifier {
    val dark = isSystemInDarkTheme()
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(if (featured) 30.dp else 24.dp)
    val glass = remember(colors, dark, featured) {
        val base = if (dark) colors.surface else Color.White
        Brush.linearGradient(
            0f to base.copy(if (dark) .84f else .88f),
            .52f to base.copy(if (featured) .4f else .64f),
            1f to (if (featured) colors.primaryContainer else base).copy(.72f)
        )
    }
    return background(glass, shape).border(1.dp, rim(dark), shape)
}

internal class GlassBackdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
}

@Composable
internal fun rememberGlassBackdrop(): GlassBackdrop? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

// Record a sibling of the navigation, never the navigation itself.
internal fun Modifier.recordPage(backdrop: GlassBackdrop?): Modifier {
    if (backdrop == null) return this
    return onGloballyPositioned { backdrop.origin = it.positionInRoot() }.drawWithContent {
        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated && !size.isEmpty()) {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop.layer)
        } else drawContent()
    }
}

@Composable
private fun Frost(backdrop: GlassBackdrop?, dark: Boolean, scrollSignal: () -> Int, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    if (backdrop != null) {
        var origin by remember { mutableStateOf(Offset.Zero) }
        Box(modifier.onGloballyPositioned { origin = it.positionInRoot() }
            .blur(12.dp).drawBehind {
                // Read scroll state in draw phase so blur updates smoothly without recomposing.
                scrollSignal()
                if (drawContext.canvas.nativeCanvas.isHardwareAccelerated && backdrop.layer.size.width > 0) {
                    val offset = backdrop.origin - origin
                    translate(offset.x, offset.y) { drawLayer(backdrop.layer) }
                }
            })
    }
    val base = if (dark) colors.surface else Color.White
    val alpha = if (backdrop == null) .95f else if (dark) .78f else .71f
    Box(modifier.background(Brush.verticalGradient(listOf(
        base.copy(alpha + .04f), base.copy(alpha - .09f), base.copy(alpha)
    ))))
}

@Composable
internal fun GlassDock(
    tab: Int,
    select: (Int) -> Unit,
    backdrop: GlassBackdrop?,
    modifier: Modifier,
    scrollSignal: () -> Int = { 0 }
) {
    val dark = isSystemInDarkTheme()
    val colors = MaterialTheme.colorScheme
    val icons = listOf(R.drawable.home, R.drawable.adjust, R.drawable.history, R.drawable.settings)
    val labels = listOf("看板", "同步", "记录", "设置")
    val names = listOf("健康看板", "同步管理", "同步记录", "设置")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val position by animateFloatAsState(tab.toFloat(), spring(.82f, 420f), label = "当前页面")
    val height = if (LocalDensity.current.fontScale > 1.3f) 80.dp else 68.dp
    Box(modifier.widthIn(max = 450.dp).fillMaxWidth().height(height)
        .shadow(10.dp, CircleShape, spotColor = colors.primary.copy(.28f), ambientColor = Color.Black.copy(.18f))
        .clip(CircleShape).border(1.dp, rim(dark, true), CircleShape)) {
        Frost(backdrop, dark, scrollSignal, Modifier.matchParentSize())
        val tint = colors.primary
        Box(Modifier.fillMaxHeight().fillMaxWidth(.25f)
            .graphicsLayer {
                val slot = position.coerceIn(0f, 3f)
                translationX = size.width * slot * if (rtl) -1 else 1
                val lift = abs(slot - round(slot)) * 2f
                scaleX = 1f + .14f * lift
                scaleY = 1f - .045f * lift
            }
            .padding(5.dp)
            .background(Brush.verticalGradient(listOf(
                Color.White.copy(if (dark) .15f else .62f),
                tint.copy(if (dark) .21f else .15f),
                tint.copy(if (dark) .14f else .09f)
            )), CircleShape)
            .border(1.dp, rim(dark, true), CircleShape))
        Row(Modifier.fillMaxSize().selectableGroup()) {
            labels.forEachIndexed { index, title ->
                val selected = tab == index
                val ink by animateColorAsState(if (selected) colors.primary else colors.onSurfaceVariant, label = "导航颜色")
                Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                    .selectable(selected, role = Role.Tab, onClick = { select(index) })
                    .semantics { contentDescription = names[index] },
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(painterResource(icons[index]), null, Modifier.size(22.dp), tint = ink)
                    Text(title, color = ink, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}
