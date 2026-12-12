package com.zhou.kebiao.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.zhou.kebiao.ui.theme.SemanticBlue
import kotlin.random.Random

/**
 * 绘制玻璃材质（调用方需已完成 clip）。
 *
 * 注意：这是 **顶层** `DrawScope` 扩展函数，不是 object 成员扩展。
 * 后者在 `drawBehind { }` 里直接调用会报 "Unresolved reference"，
 * 因为 Kotlin 需要先在 receiver 作用域里找到承载对象。
 *
 * @param baseColor 底色
 * @param baseAlpha 底色不透明度，浅色 0.80 / 深色 0.72 较通透
 * @param cornerRadius 圆角像素值，用于让菲涅尔描边贴合形状
 */
fun DrawScope.drawGlassSurface(
    baseColor: Color,
    isDark: Boolean,
    baseAlpha: Float,
    cornerRadius: Float,
) {
    val w = size.width
    val h = size.height

    // 1) 底色：半透明，让背后内容透出一点色偏
    drawRect(color = baseColor.copy(alpha = baseAlpha))

    // 2) 顶部一层极淡的高光，模拟光源在上方
    drawRect(
        brush = Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = if (isDark) 0.10f else 0.34f),
            0.38f to Color.Transparent,
        ),
    )

    // 3) 底部一层极淡的蓝调，模拟环境光反射
    drawRect(
        brush = Brush.verticalGradient(
            0.62f to Color.Transparent,
            1.0f to SemanticBlue.copy(alpha = if (isDark) 0.14f else 0.07f),
        ),
    )

    // 4) 噪点：固定种子，避免每帧抖动
    drawGrainLayer(isDark)

    // 5) 内侧菲涅尔边缘：上亮下暗
    val r = CornerRadius(cornerRadius, cornerRadius)
    val rimWidth = 1.dp.toPx()
    drawRoundRect(
        brush = Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = if (isDark) 0.30f else 0.92f),
            0.30f to Color.White.copy(alpha = if (isDark) 0.10f else 0.28f),
            0.70f to Color.Transparent,
            1.0f to SemanticBlue.copy(alpha = if (isDark) 0.22f else 0.14f),
        ),
        topLeft = Offset(rimWidth / 2f, rimWidth / 2f),
        size = Size(w - rimWidth, h - rimWidth),
        cornerRadius = r,
        style = Stroke(width = rimWidth),
    )
}

/** 噪点透明度：Arc 规范用 6%，这里按屏幕密度取 4% 更克制 */
private const val GRAIN_ALPHA = 0.04f

/**
 * 噪点层。用固定种子的随机点，保证每帧位置一致（否则会"沙沙"抖动）。
 * 点数按面积换算，控制在数千级，绘制开销可忽略。
 */
private fun DrawScope.drawGrainLayer(isDark: Boolean) {
    val area = size.width * size.height
    val count = (area / 900f).toInt().coerceIn(120, 2400)
    val rnd = Random(seed = 20240101)
    val dot = 0.7.dp.toPx()
    val alpha = GRAIN_ALPHA * if (isDark) 1.6f else 1f
    repeat(count) {
        val x = rnd.nextFloat() * size.width
        val y = rnd.nextFloat() * size.height
        // 一半白一半黑：亮暗颗粒混合才有真实颗粒感
        val c = if (rnd.nextBoolean()) Color.White else Color.Black
        drawCircle(color = c.copy(alpha = alpha), radius = dot / 2f, center = Offset(x, y))
    }
}

/**
 * 玻璃容器：把 [drawGlassSurface] 包成一个可直接用的 Box。
 *
 * 用法：
 * ```
 * LiquidGlassSurface(shape = CapsuleShape, isDark, baseColor, baseAlpha, radiusPx) {
 *     // 内容
 * }
 * ```
 */
@Composable
fun LiquidGlassSurface(
    shape: Shape,
    baseColor: Color,
    isDark: Boolean,
    baseAlpha: Float,
    cornerRadiusDp: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                drawGlassSurface(
                    baseColor = baseColor,
                    isDark = isDark,
                    baseAlpha = baseAlpha,
                    cornerRadius = cornerRadiusDp.dp.toPx(),
                )
            },
    ) {
        content()
    }
}

/** 是否支持真实背景模糊（仅用于需要更高保真度的场景） */
val supportsRealBlur: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S