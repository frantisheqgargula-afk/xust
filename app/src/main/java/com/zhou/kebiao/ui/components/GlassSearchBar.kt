package com.zhou.kebiao.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.styropyr0.prismal.PrismalBackdrop
import com.styropyr0.prismal.PrismalGlassSurface
import com.zhou.kebiao.ui.theme.InkPrimary

/**
 * 悬浮玻璃搜索栏（Prismal 真折射）。
 *
 * ## 为什么做成悬浮层
 * 液态玻璃的观感前提是「背后有东西流过」。搜索栏钉在列表顶部，
 * 滚动设置项时内容会从玻璃下方经过并被折射 —— 这才是玻璃的正确用法，
 * 也是 iOS 上同类控件的典型形态。
 *
 * 反向例子：把玻璃加在滚动流**内部**的卡片上是无效的 ——
 * 它会随内容一起滚，永远没有东西"从背后流过"，只剩一块半透明色。
 *
 * @param backdrop 采样来源，必须是**不含本控件**的内容层（通常就是滚动内容）
 */
@Composable
fun GlassSearchBar(
    backdrop: PrismalBackdrop?,
    query: String,
    onQueryChange: (String) -> Unit,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val shape = RoundedCornerShape(18.dp)
    val textColor = if (isDark) Color(0xFFE8EDF5) else InkPrimary
    val placeholderColor = if (isDark) Color(0xFF8A97A8) else Color(0xFF8A97A8)

    val content: @Composable () -> Unit = {
        Row(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("⌕", color = placeholderColor, fontSize = 15.sp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text("搜索设置项…", color = placeholderColor, fontSize = 13.sp)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = textColor, fontSize = 13.sp),
                    cursorBrush = SolidColor(textColor),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Text(
                    "×",
                    color = placeholderColor,
                    fontSize = 15.sp,
                    modifier = Modifier
                        .bouncyClick(onClick = { onQueryChange("") })
                        .padding(horizontal = 6.dp),
                )
            }
        }
    }

    if (backdrop == null) {
        // 没有采样层：用实色兜底，保证可读
        Box(
            modifier
                .clip(shape)
                .background(
                    if (isDark) Color(0xFF141A24).copy(alpha = 0.94f)
                    else Color.White.copy(alpha = 0.96f)
                ),
        ) { content() }
        return
    }

    PrismalGlassSurface(
        backdrop = backdrop,
        modifier = modifier,
        shape = { shape },
        blurRadius = 1.dp,
        tint = Color.White.copy(alpha = if (isDark) 0.04f else 0.08f),
        chromaticAberration = 0.6f,
        refractionHeightPx = with(density) { 12.dp.toPx() },
        refractionAmountPx = with(density) { 24.dp.toPx() },
    ) {
        content()
    }
}