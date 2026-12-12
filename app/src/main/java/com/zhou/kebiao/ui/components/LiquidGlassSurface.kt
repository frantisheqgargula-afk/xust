package com.zhou.kebiao.ui.components

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * 玻璃容器：把 [LiquidGlassOptics.drawLiquidGlass] 包成一个可直接用的 Box。
 *
 * 用法：
 * ```
 * LiquidGlassSurface(
 *     shape = RoundedCornerShape(24.dp),
 *     baseColor = Surface,
 *     isDark = ActivePalette.isDark,
 *     cornerRadiusDp = 24f,
 * ) {
 *     // 内容
 * }
 * ```
 *
 * 注意：玻璃只用于**悬浮层**（底栏、分段条、浮动按钮）。
 * 内容卡片请用实色 `Surface`，不要在卡片上再叠玻璃 —— 两层玻璃会浑浊。
 */
@Composable
fun LiquidGlassSurface(
    shape: Shape,
    baseColor: Color,
    isDark: Boolean,
    cornerRadiusDp: Float,
    modifier: Modifier = Modifier,
    params: GlassParams = GlassParams.Capsule,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                drawLiquidGlass(
                    baseColor = baseColor,
                    isDark = isDark,
                    cornerRadiusPx = cornerRadiusDp.dp.toPx(),
                    params = params,
                )
            },
    ) {
        content()
    }
}

/** 是否支持真实背景模糊（API 31+）。留作未来接 GLSL / RuntimeShader 的分支判断。 */
val supportsRealBlur: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S