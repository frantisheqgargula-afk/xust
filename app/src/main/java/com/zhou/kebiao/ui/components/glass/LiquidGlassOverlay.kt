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
 * ## 限制（必须知道）
 * 1. GL 层是窗口级 surface，**会盖过 Compose 的 Dialog/Popup**。
 *    所以玻璃只能放在页面底部这类不与弹窗重叠的位置。
 * 2. `captureBackdrop()` 每次刷新把背景 `draw(Canvas)` 一遍，
 *    背景复杂度高时会成为瓶颈 —— 这正是按需刷新的原因。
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