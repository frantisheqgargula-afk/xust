package com.zhou.kebiao.ui.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhou.kebiao.ui.theme.ActivePalette
import com.zhou.kebiao.ui.theme.CoralSoft
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.ErrorRed
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NavBarSurface
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.ShadowStrong
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import kotlin.math.abs
import kotlin.math.min

/**
 * 悬浮液态玻璃导航栏底部安全留白，各可滚动页面在末尾补充此高度，避免内容被遮挡。
 */
val LocalBottomBarClearance = compositionLocalOf { 0.dp }

/**
 * 零重组轻盈弹性按压微交互：
 * 仅在 GPU Draw 阶段（graphicsLayer）读取缩放动画状态，不触发组合阶段重排。
 */
fun Modifier.bouncyClick(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    haptic: Boolean = true,
    onClick: () -> Unit,
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val hapticFeedback = LocalHapticFeedback.current
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 580f),
        label = "bouncy_scale",
    )
    this
        .graphicsLayer {
            val s = scaleState.value
            scaleX = s
            scaleY = s
        }
        .clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = {
                if (haptic) hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        )
}

/**
 * 方向感知的轻快页面切换动效（仅位移 + 透明度，零离屏缩放合成，120fps 顺滑不卡顿）。
 */
fun liquidTabTransitionSpec(forward: Boolean): ContentTransform {
    val enter = slideInHorizontally(
        animationSpec = tween(durationMillis = 175, easing = FastOutSlowInEasing),
    ) { width -> if (forward) width / 18 else -width / 18 } +
        fadeIn(tween(durationMillis = 150))
    val exit = slideOutHorizontally(
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
    ) { width -> if (forward) -width / 22 else width / 22 } +
        fadeOut(tween(durationMillis = 100))
    return enter togetherWith exit
}

data class LiquidNavItem(
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0,
)

private val CapsuleCorner = 30.dp
private val CapsuleShape = RoundedCornerShape(CapsuleCorner)

/**
 * 悬浮液态玻璃底部导航栏（纯 Draw 阶段零重组实现）：
 * - 半透明磨砂光学玻璃胶囊 + 顶部高光折射边 + 轻盈环境阴影
 * - 流体液滴指示器完全在 drawBehind 中按动画进度绘制，切换时 0 重组 / 0 重布局
 * - 图标在 graphicsLayer 阶段弹簧放大与上浮 + 触觉反馈
 */
@Composable
fun LiquidGlassBottomBar(
    items: List<LiquidNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val isDark = ActivePalette.isDark
    val glassBase = NavBarSurface.copy(alpha = if (isDark) 0.82f else 0.80f)
    val topSheen = Color.White.copy(alpha = if (isDark) 0.14f else 0.56f)
    val bottomTint = SemanticBlue.copy(alpha = if (isDark) 0.12f else 0.08f)
    val rimTop = Color.White.copy(alpha = if (isDark) 0.28f else 0.88f)
    val rimBottom = SemanticBlue.copy(alpha = if (isDark) 0.22f else 0.18f)
    val dropletTop = CoralSoft.copy(alpha = if (isDark) 0.88f else 0.92f)
    val dropletBottom = SemanticBlue.copy(alpha = if (isDark) 0.24f else 0.14f)
    val dropletRimTop = Color.White.copy(alpha = if (isDark) 0.24f else 0.80f)
    val dropletRimBottom = SemanticBlue.copy(alpha = if (isDark) 0.28f else 0.18f)

    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val animatedPosState = animateFloatAsState(
        targetValue = safeIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 420f),
        label = "liquid_nav_pos",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .shadow(
                    elevation = 10.dp,
                    shape = CapsuleShape,
                    ambientColor = ShadowStrong,
                    spotColor = SemanticBlue.copy(alpha = if (isDark) 0.26f else 0.16f),
                )
                .clip(CapsuleShape)
                .background(glassBase)
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to topSheen,
                            0.45f to Color.Transparent,
                            1.0f to bottomTint,
                        )
                    )
                    val pos = animatedPosState.value
                    val count = items.size
                    val padH = 6.dp.toPx()
                    val padV = 5.dp.toPx()
                    val slotWidth = (size.width - padH * 2f) / count
                    val stretch = min(abs(pos - safeIndex), 1f) * 8.dp.toPx()
                    val pillW = (slotWidth - 4.dp.toPx() + stretch).coerceAtLeast(36.dp.toPx())
                    val pillH = size.height - padV * 2f
                    val pillX = padH + slotWidth * pos + (slotWidth - pillW) / 2f
                    val radius = CornerRadius(24.dp.toPx(), 24.dp.toPx())

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(dropletTop, dropletBottom),
                            startY = padV,
                            endY = padV + pillH,
                        ),
                        topLeft = Offset(pillX, padV),
                        size = Size(pillW, pillH),
                        cornerRadius = radius,
                    )
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(dropletRimTop, dropletRimBottom),
                            startY = padV,
                            endY = padV + pillH,
                        ),
                        topLeft = Offset(pillX, padV),
                        size = Size(pillW, pillH),
                        cornerRadius = radius,
                        style = Stroke(width = 0.8.dp.toPx()),
                    )
                }
                .drawWithContent {
                    drawContent()
                    val r = CapsuleCorner.toPx()
                    val strokeW = 1.2.dp.toPx()
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0.0f to rimTop,
                            0.55f to rimTop.copy(alpha = rimTop.alpha * 0.25f),
                            1.0f to rimBottom,
                        ),
                        cornerRadius = CornerRadius(r, r),
                        style = Stroke(width = strokeW),
                    )
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0.08f to Color.Transparent,
                            0.5f to Color.White.copy(alpha = if (isDark) 0.20f else 0.65f),
                            0.92f to Color.Transparent,
                        ),
                        start = Offset(r * 0.6f, 1.5.dp.toPx()),
                        end = Offset(size.width - r * 0.6f, 1.5.dp.toPx()),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
                .padding(horizontal = 6.dp, vertical = 5.dp),
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                items.forEachIndexed { index, item ->
                    val selected = index == safeIndex
                    val iconScaleState = animateFloatAsState(
                        targetValue = if (selected) 1.12f else 1.0f,
                        animationSpec = spring(dampingRatio = 0.56f, stiffness = 500f),
                        label = "nav_icon_scale_$index",
                    )
                    val tint by animateColorAsState(
                        targetValue = if (selected) SemanticBlue else InkTertiary,
                        animationSpec = tween(160),
                        label = "nav_tint_$index",
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .bouncyClick(pressedScale = 0.92f) { onSelect(index) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = tint,
                                modifier = Modifier
                                    .size(22.dp)
                                    .graphicsLayer {
                                        val s = iconScaleState.value
                                        scaleX = s
                                        scaleY = s
                                        translationY = if (selected) -1.dp.toPx() else 0f
                                    },
                            )
                            if (item.badgeCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .offset(x = 4.dp, y = (-2).dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(ErrorRed),
                                )
                            }
                        }
                        Text(
                            text = item.label,
                            style = TextCaption.copy(
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = tint,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 液态玻璃分段切换条（纯 Draw 阶段零重组）：
 * 滑动高光玻璃胶囊直接在 drawBehind 中绘制，0 重组 / 0 重布局。
 */
@Composable
fun LiquidSegmentedBar(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (items.isEmpty()) return
    val isDark = ActivePalette.isDark
    val outerRadius = if (compact) 12.dp else 15.dp
    val pillRadius = if (compact) 10.dp else 12.dp
    val pillHeight = if (compact) 31.dp else 36.dp
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    val pillFill = Surface.copy(alpha = if (isDark) 0.95f else 0.97f)
    val pillRimTop = Color.White.copy(alpha = if (isDark) 0.16f else 0.85f)
    val pillRimBottom = DividerLine.copy(alpha = 0.6f)

    val animatedPosState = animateFloatAsState(
        targetValue = safeIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 420f),
        label = "segment_pos",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(outerRadius))
            .background(SurfaceMuted.copy(alpha = if (isDark) 0.85f else 0.92f))
            .border(0.8.dp, DividerLine.copy(alpha = 0.85f), RoundedCornerShape(outerRadius))
            .drawBehind {
                val pad = 3.dp.toPx()
                val slotWidth = (size.width - pad * 2f) / items.size
                val pos = animatedPosState.value
                val x = pad + slotWidth * pos
                val h = size.height - pad * 2f
                val r = CornerRadius(pillRadius.toPx(), pillRadius.toPx())

                drawRoundRect(
                    color = pillFill,
                    topLeft = Offset(x, pad),
                    size = Size(slotWidth, h),
                    cornerRadius = r,
                )
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(pillRimTop, pillRimBottom),
                        startY = pad,
                        endY = pad + h,
                    ),
                    topLeft = Offset(x, pad),
                    size = Size(slotWidth, h),
                    cornerRadius = r,
                    style = Stroke(width = 0.8.dp.toPx()),
                )
            }
            .padding(3.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(pillHeight)) {
            items.forEachIndexed { index, label ->
                val selected = index == safeIndex
                val textColor by animateColorAsState(
                    targetValue = if (selected) SemanticBlue else InkSecondary,
                    animationSpec = tween(150),
                    label = "seg_color_$index",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .bouncyClick(pressedScale = 0.95f) { onSelect(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = (if (compact) TextCaption else TextBodySmall).copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
