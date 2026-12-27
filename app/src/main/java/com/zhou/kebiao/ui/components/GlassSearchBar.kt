package com.zhou.kebiao.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.styropyr0.prismal.PrismalBackdrop
import com.styropyr0.prismal.PrismalGlassSurface
import com.zhou.kebiao.ui.theme.HairlineWidth
import com.zhou.kebiao.ui.theme.IconSize
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.Space4
import com.zhou.kebiao.ui.theme.Space8
import com.zhou.kebiao.ui.theme.Space16
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TouchTargetMin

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
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(RadiusCard)
    val searchLabel = "搜索设置项"

    val content: @Composable () -> Unit = {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = TouchTargetMin)
                .then(if (focused) Modifier.border(HairlineWidth, SemanticBlue, shape) else Modifier)
                .padding(start = Space16, end = if (query.isEmpty()) Space16 else Space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                modifier = Modifier.size(IconSize),
                tint = InkSecondary,
            )
            Spacer(Modifier.width(Space8))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextBodySmall.copy(color = InkPrimary),
                cursorBrush = SolidColor(SemanticBlue),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = searchLabel },
                decorationBox = { innerTextField ->
                    Box(Modifier.heightIn(min = TouchTargetMin), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = "$searchLabel…",
                                color = InkSecondary,
                                style = TextBodySmall,
                                maxLines = 1,
                                modifier = Modifier.clearAndSetSemantics {},
                            )
                        }
                        innerTextField()
                    }
                },
            )
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(TouchTargetMin)) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "清除搜索",
                        modifier = Modifier.size(IconSize),
                        tint = InkSecondary,
                    )
                }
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
