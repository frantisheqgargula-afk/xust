package com.zhou.kebiao.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.styropyr0.prismal.PrismalBackdrop
import com.styropyr0.prismal.PrismalGlassSurface
import com.styropyr0.prismal.sources.PrismalGlassLayer
import com.styropyr0.prismal.sources.prismalGlassLayer
import com.styropyr0.prismal.sources.rememberPrismalGlassLayer

/**
 * Prismal 液态玻璃接入层。
 *
 * ## 为什么换掉 GLES 方案
 * 原先 `glass/` 目录用 GLSurfaceView + GLES 3.0 做真折射，卡在两处：
 *  1. GLSurfaceView 是**独立窗口层**，会盖住 Compose 的 Dialog / Popup；
 *  2. 取「背后像素」需要真实 `android.view.View` —— 曾把页面塞进 AndroidView，
 *     结果 content 未被渲染，整页白屏。
 *
 * PrismalAGSL 用 Compose 自己的 `GraphicsLayer`（`rememberGraphicsLayer`）记录背景，
 * 不需要 AndroidView、也不需要独立 GL 层，从根上避开这两个问题。
 *
 * ## 版本约束（实测确认，勿随意改）
 * - 依赖 `com.github.styropyr0.PrismalAGSL:Prismal:v1.0.8`（JitPack）。
 *   JitPack 是懒构建，v1.0.7 及更早**没有构建产物**（404），只能用 v1.0.8。
 * - v1.0.8 由 **Kotlin 2.4.20** 编译，本项目 Kotlin 必须 ≥ 2.4，
 *   否则报 `metadata is 2.4.0, expected 2.2.0`。
 * - v1.0.8 的 AAR 要求 **compileSdk ≥ 37**，否则 `checkDebugAarMetadata` 直接失败。
 *
 * ## 平台降级（PrismalAGSL 内部）
 * - API ≥ 33：AGSL 真折射（Liquid）
 * - API ≥ 31：RenderEffect 模糊（Standard）
 * - API < 31 ：静态磨砂（Legacy）
 * 本项目 minSdk 26，所有设备都有可用效果，只是档次不同。
 */

/**
 * 创建一个背景采样层。
 *
 * 拿到后做两件事：
 *  1. 通过 [prismalBackdrop] 挂到**背景内容**上（通常是页面最底层）
 *  2. 作为 `backdrop` 传给 [GlassPanel]
 */
@Composable
fun rememberGlassBackdrop(): PrismalGlassLayer = rememberPrismalGlassLayer()

/**
 * 把一棵 Compose 子树登记为玻璃采样来源。
 *
 * Prismal 会把这段内容的绘制结果记录进 GraphicsLayer，供玻璃按坐标采样。
 */
fun Modifier.prismalBackdrop(layer: PrismalGlassLayer): Modifier =
    this.prismalGlassLayer(layer)

/**
 * 液态玻璃面板。
 *
 * @param backdrop 采样来源
 * @param cornerRadius 圆角
 * @param tint 染色（浅色主题建议低透明度白，深色建议更低）
 * @param onDark 深色模式（影响染色与饱和度）
 */
@Composable
fun GlassPanel(
    backdrop: PrismalBackdrop,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    onDark: Boolean = false,
    tint: Color = if (onDark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.14f),
    onClick: (() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {},
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    PrismalGlassSurface(
        backdrop = backdrop,
        modifier = modifier,
        shape = { shape },
        onClick = onClick,
        blurRadius = 8.dp,
        tint = tint,
        // 色散：玻璃边缘的暖红/冷蓝分离，是"真玻璃"最易识别的特征
        chromaticAberration = 0.12f,
        refractionHeightPx = 16f,
        refractionAmountPx = 26f,
        content = content,
    )
}

/**
 * 底栏 / 胶囊型玻璃容器（Prismal 真折射版）。
 *
 * 与 [GlassPanel] 的区别：
 *  - 折射参数按**像素**换算（Prismal 的 refraction 单位是 px，不是 dp）
 *  - 模糊很小、染色很淡 —— 真实液态玻璃是"清澈"的，靠折射而不是靠雾面
 *  - 适合 64dp 高的导航栏这种「长条形、边缘占比大」的形状
 *
 * @param backdrop 采样来源。**必须**来自内容层，不能是本容器自身（否则递归）
 */
@Composable
fun PrismalCapsuleBar(
    backdrop: PrismalBackdrop?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 30.dp,
    isDark: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {},
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }

    if (backdrop == null) {
        // 没有可用背景（例如尚未测量完成）：退化为半透明底，保证可读性
        androidx.compose.foundation.layout.Box(
            modifier
                .clip(shape)
                .background(
                    if (isDark) Color(0xFF141A24).copy(alpha = 0.86f)
                    else Color.White.copy(alpha = 0.90f)
                ),
            content = content,
        )
        return
    }

    PrismalGlassSurface(
        backdrop = backdrop,
        modifier = modifier,
        shape = { shape },
        // 清澈：小模糊
        blurRadius = 2.dp,
        // 淡染色：几乎不压暗背景，折射才是主体
        tint = Color.White.copy(alpha = if (isDark) 0.05f else 0.10f),
        chromaticAberration = 0.22f,
        // 按 density 换算成真实像素：64dp 高的栏，18dp 折射带 ≈ 28%
        refractionHeightPx = with(density) { 18.dp.toPx() },
        refractionAmountPx = with(density) { 34.dp.toPx() },
        content = content,
    )
}