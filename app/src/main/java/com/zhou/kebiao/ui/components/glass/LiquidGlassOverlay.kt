package com.zhou.kebiao.ui.components.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.zhou.kebiao.ui.theme.ActivePalette

/**
 * Compose 里的液态玻璃（真折射）。
 *
 * ## 工作方式
 * 用 [AndroidView] 承载 [LiquidGlassView]（内部是 GLSurfaceView），
 * 背后内容由 [backdrop] 提供 —— 必须是玻璃**叠加在其上**的那层内容 View。
 *
 * ## 为什么需要显式 [refreshKey]
 * GLSurfaceView 不会自动感知 Compose 重组。内容变化时（切页、主题切换、滚动）
 * 需要把「变化的信号」通过 [refreshKey] 传进来，组件才会请求一次重绘。
 * 这是"按需刷新"的接口：静止时零重绘，省电。
 *
 * ## 用法
 * ```
 * // 用 Box 叠两层：底层是内容，上层是玻璃
 * Box {
 *     ContentRoot(modifier = Modifier.onGloballyPositioned { contentView = it })
 *     LiquidGlassOverlay(
 *         backdrop = contentView,
 *         params = GlassParams.capsule(ActivePalette.isDark),
 *         radiusDp = 30f,
 *     ) {
 *         // 玻璃上方的图标与文字（Compose 层级，GL 不会盖住它）
 *         NavBarContent()
 *     }
 * }
 * ```
 *
 * ## 限制（必须知道）
 * 1. **背后内容必须是另一个 View**。Compose 的 `Modifier` 无法直接"抓像素"，
 *    需要 `AndroidView` 或把内容也放进 AndroidView。
 * 2. GL 层是窗口级 surface，**会盖过 Compose 的 Dialog/Popup**。
 *    所以玻璃只能放在页面底部这类不与弹窗重叠的位置。
 * 3. `captureBackdrop()` 每帧把背景 `draw(Canvas)` 一遍，
 *    背景复杂度高时会成为瓶颈 —— 这正是按需刷新的原因。
 *
 * 如果以上限制不能接受，用 [com.zhou.kebiao.ui.components.drawLiquidGlass]
 * 的 Compose 绘制近似版本，观感差一档但零兼容风险。
 */
@Composable
fun LiquidGlassOverlay(
    backdrop: android.view.View?,
    params: GlassParams,
    radiusDp: Float,
    modifier: Modifier = Modifier,
    autoFollowScroll: Boolean = true,
    refreshKey: Any? = null,
    content: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    var glassView by remember { mutableStateOf<LiquidGlassView?>(null) }

    Box(modifier) {
        AndroidView(
            modifier = Modifier.matchParentSize(),
            factory = { ctx ->
                LiquidGlassView(ctx).apply {
                    this@apply.autoFollowScroll = autoFollowScroll
                    glassView = this
                }
            },
            update = { view ->
                view.params = params.copy(radius = radiusDp)
                view.backdropView = backdrop
            },
        )

        // 主题或参数变化时请求重绘
        LaunchedEffect(params, radiusDp, ActivePalette.isDark) {
            glassView?.params = params.copy(radius = radiusDp)
            glassView?.invalidateGlass()
        }

        // 外部内容变化（如切页）时请求重绘
        LaunchedEffect(refreshKey) {
            glassView?.invalidateGlass()
        }

        DisposableEffect(Unit) {
            glassView?.start()
            onDispose {
                glassView?.stop()
                glassView = null
            }
        }

        // 玻璃上方的图标/文字：画在 Compose 层，不受 GL 影响
        content()
    }
}

/**
 * 把 Compose 内容转成可被玻璃抓取像素的 View。
 *
 * `captureBackdrop()` 需要一个真实的 `View` 才能 `draw(Canvas)`。
 * 用法与 [LiquidGlassOverlay] 配合：把页面内容包在这里，作为 backdrop 传进去。
 */
@Composable
fun GlassBackdropHost(
    modifier: Modifier = Modifier,
    onViewReady: (android.view.View) -> Unit,
    content: @Composable () -> Unit,
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            android.widget.FrameLayout(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                onViewReady(this)
            }
        },
    )
}