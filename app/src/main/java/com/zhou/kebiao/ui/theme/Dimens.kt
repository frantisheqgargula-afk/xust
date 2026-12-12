package com.zhou.kebiao.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// ============================================================
// 圆角
// ============================================================

/** 课表网格课程块圆角：现代通透的 9dp 圆角。 */
val RadiusChip = 9.dp

/** 列表类卡片圆角。 */
val RadiusCard = 18.dp

/** 弹窗与面板圆角。 */
val RadiusPanel = 24.dp

/** 小控件（标签胶囊、徽标）圆角。 */
val RadiusPill = 10.dp

// ============================================================
// 阴影与层级
// ============================================================

val ShadowSoft: Color get() = ActivePalette.shadowSoft
val ShadowStrong: Color get() = ActivePalette.shadowStrong

val ElevationCard = 2.dp
val ElevationPanel = 8.dp

// ============================================================
// 间距刻度（4pt 基准）
// ============================================================
//
// 为什么要有这套刻度：
// 统计改造前的代码，间距用了 40 多种不同数值（3.5 / 5 / 7 / 9 / 11 / 15 / 31 …），
// 视觉节奏必然散乱 —— 这不是"设计"，是随手写。
//
// 统一到 4 的倍数后，相邻元素的距离关系变得可预测：
//   组内 4 / 8，组间 12 / 16，区块间 24 / 32
// 参考 Arc / Linear 等现代工具类产品的做法。

/** 2dp：极紧，仅用于图标与文字之间这类微型间隙。 */
val Space2 = 2.dp

/** 4dp：元素内部最小间隙（图标与标签、徽标内边距）。 */
val Space4 = 4.dp

/** 6dp：紧凑列表项之间的间隙。 */
val Space6 = 6.dp

/** 8dp：组内标准间隙。 */
val Space8 = 8.dp

/** 12dp：组间距。 */
val Space12 = 12.dp

/** 16dp：卡片内边距 / 区块间距。 */
val Space16 = 16.dp

/** 20dp：页面左右边距（窄屏友好）。 */
val Space20 = 20.dp

/** 24dp：大区块间距。 */
val Space24 = 24.dp

/** 32dp：分节之间的留白。 */
val Space32 = 32.dp

// 语义化别名（优先使用这些，让代码读起来是"意图"而不是"数字"）

/** 卡片内部横向/纵向内边距。 */
val CardPadding = Space16

/** 页面左右安全边距。 */
val PagePaddingH = Space20

/** 列表项之间的垂直间隙。 */
val ListItemGap = Space8

/** 相邻卡片之间的间隙。 */
val CardGap = Space12

/** 标题与内容之间的间隙。 */
val TitleGap = Space8

// ============================================================
// 控件尺寸
// ============================================================

/** 最小可点击高度（无障碍标准 48dp）。 */
val TouchTargetMin = 48.dp

/** 图标标准尺寸。 */
val IconSize = 20.dp

/** 图标小尺寸（列表次要位置）。 */
val IconSizeSmall = 16.dp

/** 底部导航栏高度。 */
val NavBarHeight = 64.dp

/** 描边宽度（0.5pt 细线在 1x 屏几乎不可见，用 0.8dp 折中）。 */
val HairlineWidth = 0.8.dp