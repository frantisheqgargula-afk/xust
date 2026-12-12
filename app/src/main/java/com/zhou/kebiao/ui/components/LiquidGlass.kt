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
import com.zhou.kebiao.ui.theme.ShadowSoft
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
    /**
     * 液态玻璃的采样来源（可选）。
     *
     * 传了就用 Prismal 做真折射；不传则退回原绘制近似版。
     *
     * 为什么是可选：Prismal 需要「玻璃背后的内容」被记录成 GraphicsLayer，
     * 而记录动作由页面层负责（见 AppRoot）。若页面没有提供，
     * 强行画玻璃只会得到一块纯色，不如用绘制近似版。
     */
    backdrop: com.styropyr0.prismal.PrismalBackdrop? = null,
) {
    if (items.isEmpty()) return
    val isDark = ActivePalette.isDark
    // 底色更透：玻璃的通透感来自"能看到背后"，而不是靠不透明度堆出来
    val glassBase = NavBarSurface.copy(alpha = if (isDark) 0.72f else 0.78f)
    val dropletTop = CoralSoft.copy(alpha = if (isDark) 0.92f else 0.96f)
    val dropletBottom = SemanticBlue.copy(alpha = if (isDark) 0.20f else 0.10f)
    val dropletRimTop = Color.White.copy(alpha = if (isDark) 0.26f else 0.88f)
    val dropletRimBottom = SemanticBlue.copy(alpha = if (isDark) 0.24f else 0.14f)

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
        /*
         * 玻璃底：有 backdrop 时用 Prismal 真折射，否则用绘制近似版。
         *
         * 两者共用同一套「液滴指示器 + 图标布局」，只换底层材质，
         * 保证切换材质时交互与排版完全不变。
         */
        PrismalCapsuleBar(
            backdrop = backdrop,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                // 单层柔和环境阴影：玻璃靠边缘折射定义体积，重投影会压死通透感
                .then(
                    if (backdrop == null) {
                        Modifier.shadow(
                            elevation = 6.dp,
                            shape = CapsuleShape,
                            ambientColor = ShadowSoft,
                            spotColor = ShadowSoft,
                        )
                    } else {
                        Modifier
                    }
                ),
            cornerRadius = CapsuleCorner,
            isDark = isDark,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        // 只有退回绘制近似版时才画玻璃底；Prismal 版已经在下面有了
                        if (backdrop == null) {
                            drawLiquidGlass(
                                baseColor = glassBase,
                                isDark = isDark,
                                cornerRadiusPx = CapsuleCorner.toPx(),
                                params = GlassParams.Capsule,
                            )
                        }

                        // 液滴指示器（在玻璃之上、内容之下）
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
    /**
     * 真折射的采样来源（可选）。
     *
     * 传了就换 Prismal 玻璃底，不传保持原来的绘制近似（默认，兼容所有调用方）。
     * 注意：backdrop **不能**是包含本控件自身的图层，否则会递归采样。
     */
    backdrop: com.styropyr0.prismal.PrismalBackdrop? = null,
) {
    if (items.isEmpty()) return
    val isDark = ActivePalette.isDark
    val outerRadius = if (compact) 12.dp else 15.dp
    val pillRadius = if (compact) 10.dp else 12.dp
    val pillHeight = if (compact) 31.dp else 36.dp
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    val pillFill = Surface.copy(alpha = if (isDark) 0.98f else 1f)
    val pillRimTop = Color.White.copy(alpha = if (isDark) 0.18f else 0.9f)
    val pillRimBottom = DividerLine.copy(alpha = 0.55f)

    val animatedPosState = animateFloatAsState(
        targetValue = safeIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 420f),
        label = "segment_pos",
    )

    val density = androidx.compose.ui.platform.LocalDensity.current

    /** 底层的绘制：玻璃底 + 选中块。抽成 lambda 供两种容器复用。 */
    val drawBase: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
        if (backdrop == null) {
            // 没有真折射来源：用绘制近似（原行为）
            drawLiquidGlass(
                baseColor = SurfaceMuted.copy(alpha = if (isDark) 0.72f else 0.80f),
                isDark = isDark,
                cornerRadiusPx = outerRadius.toPx(),
                params = GlassParams.Segment,
            )
        }
        // 选中块的滑块（两种模式共用）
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
                // 选中块的柔和投影（单层，不用重阴影）
                drawRoundRect(
                    color = Color.Black.copy(alpha = if (isDark) 0.18f else 0.05f),
                    topLeft = Offset(x, pad + 1.dp.toPx()),
                    size = Size(slotWidth, h),
                    cornerRadius = r,
                    style = Stroke(width = 0.5.dp.toPx()),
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

    if (backdrop != null) {
        // 真折射版：Prismal 玻璃底 + 上面的滑块与文字
        PrismalCapsuleBar(
            backdrop = backdrop,
            modifier = modifier.fillMaxWidth(),
            cornerRadius = outerRadius,
            isDark = isDark,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind(drawBase)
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
        }  // 关闭 PrismalCapsuleBar 的 content lambda
    } else {
        /*
         * 绘制近似版（无 backdrop 时的默认，与改造前完全一致）。
         * 保留它既兼容所有老调用方，也能在没提供采样层时安全退化。
         */
        Box(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(outerRadius))
                .drawBehind(drawBase)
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
}