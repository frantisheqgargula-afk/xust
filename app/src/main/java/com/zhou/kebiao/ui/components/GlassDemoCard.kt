package com.zhou.kebiao.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.styropyr0.prismal.PrismalGlassSurface
import com.styropyr0.prismal.sources.prismalGlassLayer
import com.styropyr0.prismal.sources.rememberPrismalGlassLayer
import com.zhou.kebiao.ui.theme.TextCaption

/**
 * 液态玻璃演示卡（Prismal AGSL）。
 *
 * ## 为什么背景要带**高频图案**
 * 第一版用了平滑渐变做背景，结果玻璃看起来只是"一张渐变卡片"，
 * 完全看不出折射 —— 因为平滑渐变折射前后几乎一样。
 *
 * 折射的本质是"背景像素被偏移了"，要**看得出**偏移，背景必须有可辨识的
 * 细节（条纹、网格、文字基线）。这也是原项目 demo 用同心圆和文字行的原因。
 *
 * 所以这里：
 *  - 背景画等距**斜条纹 + 网格 + 色块**，折射一带过就会明显扭动
 *  - 玻璃**只占中间一块**，四周留出原始图案作对比
 *  - 玻璃边缘的条纹会弯曲、色散会让边缘泛起彩色 —— 这才叫玻璃
 */
@Composable
fun GlassDemoCard(
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val backdrop = rememberPrismalGlassLayer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val cardCorner = 14.dp
    val glassCorner = 20.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(cardCorner)),
    ) {
        /* ---------- 采样源：高频图案背景 ---------- */
        Box(
            Modifier
                .matchParentSize()
                .prismalGlassLayer(backdrop)
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF2B5CE6), Color(0xFF12B8B8), Color(0xFFFF7A5C))
                    )
                )
                .drawBehind {
                    // 斜条纹：折射时最容易看出"扭动"
                    val stripeW = 9.dp.toPx()
                    val gap = 22.dp.toPx()
                    val paint = androidx.compose.ui.graphics.Paint().apply {
                        color = Color.White.copy(alpha = 0.42f)
                        strokeWidth = stripeW
                    }
                    var x = -size.height
                    while (x < size.width + size.height) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.30f),
                            start = Offset(x, 0f),
                            end = Offset(x + size.height, size.height),
                            strokeWidth = stripeW,
                        )
                        x += gap
                    }
                    // 网格线：提供第二个方向的参照
                    var gx = 0f
                    while (gx <= size.width) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.16f),
                            start = Offset(gx, 0f),
                            end = Offset(gx, size.height),
                            strokeWidth = 1.dp.toPx(),
                        )
                        gx += 34.dp.toPx()
                    }
                    var gy = 0f
                    while (gy <= size.height) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.16f),
                            start = Offset(0f, gy),
                            end = Offset(size.width, gy),
                            strokeWidth = 1.dp.toPx(),
                        )
                        gy += 34.dp.toPx()
                    }
                    // 深色压一块，制造明暗对比，折射带过时更明显
                    drawRect(
                        color = Color(0x55000000),
                        topLeft = Offset(size.width * 0.52f, 0f),
                        size = Size(size.width * 0.48f, size.height),
                    )
                }
        )

        /* ---------- 背景上的文字：折射会让字变宽/错位 ---------- */
        Column(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = 14.dp, top = 12.dp)
        ) {
            Text(
                "折射测试 · 背景条纹",
                style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White.copy(alpha = 0.95f),
                fontSize = 11.sp,
            )
            Text(
                "玻璃盖住的部分，条纹会弯曲",
                style = TextCaption,
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 10.sp,
            )
        }

        /* ---------- 玻璃：只占中间一块，四周露出原图作对比 ---------- */
        PrismalGlassSurface(
            backdrop = backdrop,
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.72f)
                .height(84.dp),
            shape = { RoundedCornerShape(glassCorner) },
            /*
             * 调参目标：**清澈**而不是雾面。
             *
             * 第一版 blur 3dp + tint 0.12，把条纹对比压掉了，看起来像一块磨砂白，
             * 折射的"弯曲感"就被糊没了。真实液态玻璃是几乎不模糊的 ——
             * 体积感来自边缘折射，不是来自模糊。
             */
            blurRadius = 0.8.dp,
            tint = Color.White.copy(alpha = if (isDark) 0.03f else 0.06f),
            // 色散加强：条纹交界处能看出暖红/冷蓝分离
            chromaticAberration = 1.1f,
            /*
             * 注意：Prismal 的折射参数单位是**像素**，不是 dp。
             * 默认值 16f/32f 在 3x 屏上只有极细一条，肉眼看不出折射。
             * 这里按 density 换算成真实像素（20dp / 44dp），
             * 让边缘折射带足够宽，条纹才看得出弯曲。
             */
            refractionHeightPx = with(density) { 20.dp.toPx() },
            refractionAmountPx = with(density) { 44.dp.toPx() },
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    "Prismal 液态玻璃",
                    style = TextCaption.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    ),
                    color = Color.White,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "看边缘：条纹弯曲 · 泛彩色",
                    style = TextCaption,
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 10.sp,
                )
            }
        }
    }
}