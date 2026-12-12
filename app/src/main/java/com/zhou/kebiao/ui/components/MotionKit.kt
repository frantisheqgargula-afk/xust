package com.zhou.kebiao.ui.components

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * 动效基础设施（MotionKit）。
 *
 * ## 设计原则（沿用项目已有范式）
 * 动画值**只在 `graphicsLayer` / `drawBehind` 阶段读取**，不触发组合期重组。
 * 现有 `bouncyClick` 与 `LiquidGlassBottomBar` 都是这个思路，新动效保持一致。
 *
 * ## 无障碍
 * 系统开启「移除动画」（`ANIMATOR_DURATION_SCALE == 0`）时全部退化为瞬时，
 * 这是 Android 的无障碍约定，不能因为"想要动效"而忽略。
 */

/** 统一弹簧规格：与现有 bouncyClick / 底栏一致，保证手感统一 */
object Springs {
    /** 按压回弹：快速、略有弹性 */
    val Press = spring<Float>(dampingRatio = 0.56f, stiffness = 580f)

    /** 位移到位：稳、不过冲 */
    val Settle = spring<Float>(dampingRatio = 0.74f, stiffness = 420f)

    /** 角标/数字弹跳：明显过冲，用于强调 */
    val Pop = spring<Float>(dampingRatio = 0.42f, stiffness = 600f)

    /** 抖动：高阻尼、快速衰减 */
    val Shake = spring<Float>(dampingRatio = 0.22f, stiffness = 900f)
}

/**
 * 系统是否开启了「移除动画」。
 *
 * 为 true 时所有动效应退化为瞬时（直接到位，不做过渡）。
 * 这是无障碍/省电设置，必须尊重。
 */
@Composable
fun reduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * 校验失败抖动。
 *
 * @param trigger 每次自增触发一次抖动。传 0 表示未触发。
 *
 * 实现：用 [Animatable] 从 1 衰减到 0，位移取 ±衰减值的组合，
 * 比固定 `tween` 的多段 `keyframes` 更省代码，且停止过程自然。
 * 全程只在 `graphicsLayer` 读值，零重组。
 */
@Composable
fun Modifier.shake(trigger: Int, amplitudeDp: Float = 8f): Modifier {
    if (trigger == 0) return this
    if (reduceMotion()) return this

    val anim = remember { Animatable(0f) }
    LaunchedEffect(trigger) {
        anim.snapTo(1f)
        anim.animateTo(0f, Springs.Shake)
    }

    return this.graphicsLayer {
        // 正负交替 + 衰减：sin 近似用 (value*2-1) 的符号翻转不足，
        // 这里直接用衰减值本身作为幅度，方向按动画进度做一次往返
        val v = anim.value
        val swing = if (v > 0.5f) -1f else 1f
        translationX = v * amplitudeDp.dp.toPx() * swing
    }
}

/**
 * 轻微上浮进入：用于列表项首次出现。
 *
 * 与"缩放进入"的区别：只做位移 + 透明度，不触发离屏合成，
 * 在长列表里不会掉帧（项目原来的 tab 切换动画也遵循这条）。
 */
@Composable
fun Modifier.riseIn(delayMs: Int = 0, distanceDp: Float = 10f): Modifier {
    if (reduceMotion()) return this

    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (delayMs > 0) kotlinx.coroutines.delay(delayMs.toLong())
        anim.animateTo(1f, Springs.Settle)
    }

    return this.graphicsLayer {
        val v = anim.value
        translationY = (1f - v) * distanceDp.dp.toPx()
        alpha = v
    }
}