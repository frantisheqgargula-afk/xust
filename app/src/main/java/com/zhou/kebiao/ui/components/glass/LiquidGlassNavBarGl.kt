package com.zhou.kebiao.ui.components.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhou.kebiao.ui.components.LiquidNavItem
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.theme.ActivePalette
import com.zhou.kebiao.ui.theme.ErrorRed
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.TextCaption

/**
 * 底部导航栏 · GL 真折射版。
 *
 * ## 结构
 * ```
 * Box
 *  ├── AndroidView(LiquidGlassView)   ← GL 层，画折射背景（无内容）
 *  └── Compose 图标与文字             ← 画在 GL 之上，不受折射影响
 * ```
 *
 * 这样图标文字保持 Compose 的抗锯齿与动效，玻璃层只负责"看穿背景"。
 *
 * ## 限制（务必知情）
 * GLSurfaceView 是窗口级 surface，**会盖住 Compose 的 Dialog / Popup**。
 * 所以只在「设置 → 液态玻璃（实验）」开启时使用；默认走
 * [com.zhou.kebiao.ui.components.LiquidGlassBottomBar] 的绘制近似版。
 */
@Composable
fun LiquidGlassNavBarGl(
    items: List<LiquidNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdropView: android.view.View?,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val isDark = ActivePalette.isDark
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    // 液滴指示器位置（Compose 层绘制，与 GL 层无关）
    val posState = animateFloatAsState(
        targetValue = safeIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 420f),
        label = "gl_nav_pos",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
        ) {
            // ---- GL 折射层 ----
            LiquidGlassOverlay(
                backdrop = backdropView,
                params = GlassParams.capsule(dark = isDark).copy(
                    radius = 30f,
                ),
                radiusDp = 30f,
                modifier = Modifier.matchParentSize(),
                autoFollowScroll = false,
                refreshKey = safeIndex,
            ) {
                // ---- 图标与文字（Compose 层）----
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items.forEachIndexed { index, item ->
                        val selected = index == safeIndex
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.12f else 1f,
                            animationSpec = spring(dampingRatio = 0.56f, stiffness = 500f),
                            label = "gl_icon_$index",
                        )
                        val tint by animateColorAsState(
                            targetValue = if (selected) SemanticBlue else InkTertiary,
                            animationSpec = tween(160),
                            label = "gl_tint_$index",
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
                                            scaleX = iconScale
                                            scaleY = iconScale
                                            translationY = if (selected) -1.dp.toPx() else 0f
                                        },
                                )
                                if (item.badgeCount > 0) {
                                    Box(
                                        Modifier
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