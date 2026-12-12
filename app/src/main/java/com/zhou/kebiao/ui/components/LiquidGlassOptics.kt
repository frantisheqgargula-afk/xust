package com.zhou.kebiao.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.zhou.kebiao.ui.theme.SemanticBlue
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random

/**
 * 液态玻璃光学参数。
 *
 * ## 来源
 * 参数取自 `liquid-glass.js` 的 14 套预设（WebGL2 真实折射引擎）。
 * 原引擎用 SDF 距离场 + 法线梯度做**真实背景折射**，本项目 minSdk 26 无法直接移植 GLSL，
 * 因此保留**全部光学参数语义**，用 Compose 绘制近似：能还原的边缘特征尽量还原，
 * 无法还原的部分（真实背景像素采样）用等效的观感补偿。
 *
 * ## 各参数含义（与原引擎一致）
 * - [bevel] 边缘厚度：折射与菲涅尔高光发生在多宽的边带内
 * - [refr]  折射强度：边缘处背景偏移量
 * - [mag]   内部放大率：玻璃内部对背景的轻微放大
 * - [disp]  色散强度：RGB 三通道折射率差，产生彩色边缘
 * - [frost] 磨砂量：内部模糊程度
 * - [tintAlpha] 染色不透明度
 * - [lightX]/[lightY] 光源方向（决定高光落在哪条边）
 */
data class GlassParams(
    val bevel: Float = 17f,
    val refr: Float = 26f,
    val mag: Float = 0.06f,
    val disp: Float = 0.15f,
    val frost: Float = 0.12f,
    val tintAlpha: Float = 0.10f,
    val lightX: Float = -0.6f,
    val lightY: Float = -1f,
    val shadow: Float = 1f,
) {
    companion object {
        /** 底部导航栏与药丸按钮：中折射 + 轻磨砂（原预设 capsule） */
        val Capsule = GlassParams()

        /** 分段切换条：低折射，靠 tint 提亮（原预设 segment） */
        val Segment = GlassParams(
            bevel = 12f, refr = 16f, mag = 0.10f, disp = 0.06f,
            frost = 0f, tintAlpha = 0.18f,
        )

        /** 小圆角开关块：高放大强色散（原预设 toggle） */
        val Toggle = GlassParams(
            bevel = 15f, refr = 24f, mag = 0.12f, disp = 0.18f,
            frost = 0f, tintAlpha = 0.10f,
        )

        /** 最柔的浮起菜单：高磨砂（原预设 fab） */
        val Fab = GlassParams(
            bevel = 15f, refr = 22f, mag = 0.04f, disp = 0.08f,
            frost = 0.20f, tintAlpha = 0.12f,
        )
    }
}

/**
 * 绘制液态玻璃材质。调用方需已完成 clip。
 *
 * 注意：这是 **顶层** `DrawScope` 扩展函数。若写成 object 的成员扩展，
 * 在 `drawBehind { }` 里直接调用会报 "Unresolved reference"，
 * 因为 Kotlin 需要先在 receiver 作用域里找到承载对象。
 *
 * @param baseColor 底色
 * @param isDark    深色模式（影响高光与暗环强度）
 * @param cornerRadiusPx 圆角像素值
 * @param params    光学参数
 */
fun DrawScope.drawLiquidGlass(
    baseColor: Color,
    isDark: Boolean,
    cornerRadiusPx: Float,
    params: GlassParams = GlassParams.Capsule,
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val dpr = density
    // bevel 单位是 dp（与原引擎一致），转成像素做边缘带
    val bevelPx = (params.bevel * dpr).coerceAtMost(minOf(w, h) * 0.45f)

    // ---------- 1. 底色 ----------
    drawRect(color = baseColor)

    // ---------- 2. 顶部受光渐变 ----------
    drawRect(
        brush = Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = if (isDark) 0.10f else 0.30f),
            0.42f to Color.Transparent,
        ),
    )

    // ---------- 3. 底部环境反射 ----------
    drawRect(
        brush = Brush.verticalGradient(
            0.58f to Color.Transparent,
            1.0f to SemanticBlue.copy(alpha = if (isDark) 0.12f else 0.06f),
        ),
    )

    // ---------- 4. 磨砂近似 ----------
    // 原引擎按 frost 做 9 次多点采样模糊。Compose 无背景纹理可用，
    // 改用一层低透明度中性色 + 更密的噪点，观感接近"雾面"。
    if (params.frost > 0.01f) {
        drawRect(color = Color.White.copy(alpha = params.frost * if (isDark) 0.10f else 0.16f))
    }

    // ---------- 5. 噪点 ----------
    drawGrainLayer(isDark, densityMultiplier = 1f + params.frost)

    // ---------- 6. 内侧菲涅尔边缘 ----------
    val r = CornerRadius(cornerRadiusPx, cornerRadiusPx)
    val rimWidth = (0.8f * dpr).coerceAtLeast(1f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = if (isDark) 0.30f else 0.90f),
            0.30f to Color.White.copy(alpha = if (isDark) 0.10f else 0.26f),
            0.68f to Color.Transparent,
            1.0f to SemanticBlue.copy(alpha = if (isDark) 0.20f else 0.12f),
        ),
        topLeft = Offset(rimWidth / 2f, rimWidth / 2f),
        size = Size(w - rimWidth, h - rimWidth),
        cornerRadius = r,
        style = Stroke(width = rimWidth),
    )

    // ---------- 7. 内侧暗环（全内反射） ----------
    // 原引擎：darkRim = exp(-((t-0.085)/0.075)^2) * 0.125/0.20
    val tirWidth = (bevelPx * 0.16f).coerceAtLeast(0.9f * dpr)
    val tirInset = bevelPx * 0.085f
    drawRoundRect(
        color = Color.Black.copy(alpha = if (isDark) 0.20f else 0.085f),
        topLeft = Offset(tirInset, tirInset),
        size = Size(w - tirInset * 2f, h - tirInset * 2f),
        cornerRadius = CornerRadius(
            (cornerRadiusPx - tirInset).coerceAtLeast(0f),
            (cornerRadiusPx - tirInset).coerceAtLeast(0f),
        ),
        style = Stroke(width = tirWidth),
    )

    // ---------- 8. 边缘色散 ----------
    drawChromaticFringe(w, h, cornerRadiusPx, params, isDark)

    // ---------- 9. 定向镜面高光 ----------
    drawDirectionalSpecular(w, h, cornerRadiusPx, params, isDark)
}

/** 噪点不透明度：原引擎没有噪点，这里保留少量以免纯渐变显得"塑料" */
private const val GRAIN_ALPHA = 0.03f

/**
 * 边缘色散：R / G / B 三通道按不同折射率错位，在边缘形成彩色细边。
 */
private fun DrawScope.drawChromaticFringe(
    w: Float,
    h: Float,
    cornerRadiusPx: Float,
    params: GlassParams,
    isDark: Boolean,
) {
    if (params.disp <= 0.01f) return
    val dpr = density
    val offset = (params.disp * 4.2f * dpr).coerceIn(0.4f * dpr, 2.4f * dpr)
    val alpha = (params.disp * 0.30f).coerceIn(0.02f, 0.16f) * if (isDark) 1.25f else 1f
    val thin = (0.7f * dpr).coerceAtLeast(0.6f)

    // 暖侧（红）：向内偏移
    drawRoundRect(
        color = Color(0xFFFF5A4D).copy(alpha = alpha),
        topLeft = Offset(offset, offset),
        size = Size(w - offset * 2f, h - offset * 2f),
        cornerRadius = CornerRadius(
            (cornerRadiusPx - offset).coerceAtLeast(0f),
            (cornerRadiusPx - offset).coerceAtLeast(0f),
        ),
        style = Stroke(width = thin),
    )
    // 冷侧（蓝）：向外偏移
    drawRoundRect(
        color = Color(0xFF4DA6FF).copy(alpha = alpha),
        topLeft = Offset(-offset * 0.55f, -offset * 0.55f),
        size = Size(w + offset * 1.1f, h + offset * 1.1f),
        cornerRadius = CornerRadius(cornerRadiusPx + offset * 0.55f, cornerRadiusPx + offset * 0.55f),
        style = Stroke(width = thin),
    )
}

/**
 * 定向镜面高光：按光源方向在对应边缘画一段渐变亮边。
 */
private fun DrawScope.drawDirectionalSpecular(
    w: Float,
    h: Float,
    cornerRadiusPx: Float,
    params: GlassParams,
    isDark: Boolean,
) {
    val dpr = density
    val topLight = params.lightY < 0f
    val strength = if (isDark) 0.34f else 0.62f

    if (topLight) {
        val y = (1.4f * dpr).coerceAtMost(h * 0.2f)
        drawLine(
            brush = Brush.horizontalGradient(
                0.02f to Color.Transparent,
                0.30f to Color.White.copy(alpha = strength * topLightFalloff(0.3f)),
                0.50f to Color.White.copy(alpha = strength),
                0.70f to Color.White.copy(alpha = strength * topLightFalloff(0.7f)),
                0.98f to Color.Transparent,
            ),
            start = Offset(cornerRadiusPx * 0.5f, y),
            end = Offset(w - cornerRadiusPx * 0.5f, y),
            strokeWidth = (1.1f * dpr).coerceAtLeast(1f),
        )
    } else {
        val y = h - (1.4f * dpr).coerceAtMost(h * 0.2f)
        drawLine(
            brush = Brush.horizontalGradient(
                0.02f to Color.Transparent,
                0.5f to Color.White.copy(alpha = strength * 0.5f),
                0.98f to Color.Transparent,
            ),
            start = Offset(cornerRadiusPx * 0.5f, y),
            end = Offset(w - cornerRadiusPx * 0.5f, y),
            strokeWidth = (0.9f * dpr).coerceAtLeast(0.8f),
        )
    }
}

/** 高光沿横向的衰减（中间最亮，两端淡出） */
private fun topLightFalloff(pos: Float): Float {
    val d = abs(pos - 0.5f) * 2f
    return (1f - d).coerceIn(0f, 1f).pow(0.55f)
}

/**
 * 噪点层。固定种子，保证每帧位置一致（否则会"沙沙"抖动）。
 */
private fun DrawScope.drawGrainLayer(isDark: Boolean, densityMultiplier: Float) {
    val area = size.width * size.height
    val base = (area / 900f).toInt().coerceIn(120, 2400)
    val count = (base * densityMultiplier).toInt().coerceIn(120, 3200)
    val rnd = Random(seed = 20240101)
    val dot = 0.7.dp.toPx()
    val alpha = GRAIN_ALPHA * if (isDark) 1.6f else 1f
    repeat(count) {
        val x = rnd.nextFloat() * size.width
        val y = rnd.nextFloat() * size.height
        val c = if (rnd.nextBoolean()) Color.White else Color.Black
        drawCircle(color = c.copy(alpha = alpha), radius = dot / 2f, center = Offset(x, y))
    }
}