package com.zhou.kebiao.ui.theme

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import com.zhou.kebiao.data.Course

/**
 * 主题风格枚举：
 * - ICE_BLUE：清爽冰蓝（默认，对标现代 iOS / XATune 通透质感）
 * - DYNAMIC：Material You 动态取色（Android 12+ 跟随壁纸配色）
 * - WARM_CREAM：暖奶油经典（保留原版纸感风格）
 */
enum class AppThemeStyle(val label: String, val subtitle: String) {
    ICE_BLUE("清爽冰蓝", "净白底色 + 现代通透蓝，默认推荐"),
    DYNAMIC("动态取色", "Android 12+ 跟随系统壁纸自动配色"),
    WARM_CREAM("暖奶油经典", "柔和纸感暖色，延续经典配色"),
}

enum class DarkModeOption(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}

/**
 * 完整语义调色板，由 [ActivePalette] 动态驱动，支持运行时一键切换主题与深浅模式。
 */
data class AppPalette(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceMuted: Color,
    val navBarSurface: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val inkDisabled: Color,
    val dividerLine: Color,
    val rowLine: Color,
    val coralSoft: Color,
    val coral: Color,
    val coralDeep: Color,
    val semanticBlue: Color,
    val nextCourseFill: Color,
    val pastCourseFill: Color,
    val inactiveCourseFill: Color,
    val inactiveCourseText: Color,
    val todayBadge: Color,
    val onTodayBadge: Color,
    val todayColumnTint: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val heroOnBg: Color,
    val urgentFill: Color,
    val urgentText: Color,
    val missingFieldBackground: Color,
    val missingFieldBorder: Color,
    val errorRed: Color,
    val shadowSoft: Color,
    val shadowStrong: Color,
    val courseTones: List<CourseTone>,
)

data class CourseTone(
    val fill: Color,
    val bar: Color,
    val onFill: Color = Color(0xFF111827),
)

// ── 课程色板（浅色通透现代 / 深色低眩光宝石色调）──

val IceLightCourseTones = listOf(
    CourseTone(Color(0xFFE0F2FE), Color(0xFF0284C7), Color(0xFF0C4A6E)), // 天空蓝
    CourseTone(Color(0xFFE0E7FF), Color(0xFF4F46E5), Color(0xFF312E81)), // 靛青蓝
    CourseTone(Color(0xFFCCFBF1), Color(0xFF0D9488), Color(0xFF134E4A)), // 薄荷青
    CourseTone(Color(0xFFDCFCE7), Color(0xFF16A34A), Color(0xFF14532D)), // 翡翠绿
    CourseTone(Color(0xFFFEF3C7), Color(0xFFD97706), Color(0xFF78350F)), // 琥珀金
    CourseTone(Color(0xFFFCE7F3), Color(0xFFDB2777), Color(0xFF831843)), // 樱花粉
    CourseTone(Color(0xFFEDE9FE), Color(0xFF7C3AED), Color(0xFF4C1D95)), // 薰衣草紫
    CourseTone(Color(0xFFFFEDD5), Color(0xFFEA580C), Color(0xFF7C2D12)), // 蜜桃橙
    CourseTone(Color(0xFFCFFAFE), Color(0xFF0891B2), Color(0xFF164E63)), // 冰川青
    CourseTone(Color(0xFFFFE4E6), Color(0xFFE11D48), Color(0xFF881337)), // 珊瑚玫红
)

val IceDarkCourseTones = listOf(
    CourseTone(Color(0xFF15324A), Color(0xFF38BDF8), Color(0xFFE0F2FE)),
    CourseTone(Color(0xFF1F2752), Color(0xFF818CF8), Color(0xFFE0E7FF)),
    CourseTone(Color(0xFF133836), Color(0xFF2DD4BF), Color(0xFFCCFBF1)),
    CourseTone(Color(0xFF153826), Color(0xFF4ADE80), Color(0xFFDCFCE7)),
    CourseTone(Color(0xFF3F2E14), Color(0xFFFBBF24), Color(0xFFFEF3C7)),
    CourseTone(Color(0xFF441B33), Color(0xFFF472B6), Color(0xFFFCE7F3)),
    CourseTone(Color(0xFF2E1E4F), Color(0xFFA78BFA), Color(0xFFEDE9FE)),
    CourseTone(Color(0xFF442414), Color(0xFFFB923C), Color(0xFFFFEDD5)),
    CourseTone(Color(0xFF123642), Color(0xFF22D3EE), Color(0xFFCFFAFE)),
    CourseTone(Color(0xFF451925), Color(0xFFFB7185), Color(0xFFFFE4E6)),
)

val WarmLightCourseTones = listOf(
    CourseTone(Color(0xFFCFDFEA), Color(0xFF6E93AE), Color(0xFF241F1A)),
    CourseTone(Color(0xFFF7CFC5), Color(0xFFE8836F), Color(0xFF241F1A)),
    CourseTone(Color(0xFFCFE4E5), Color(0xFF6E9EA2), Color(0xFF241F1A)),
    CourseTone(Color(0xFFF2D4D8), Color(0xFFC07787), Color(0xFF241F1A)),
    CourseTone(Color(0xFFD8E0CF), Color(0xFF82956F), Color(0xFF241F1A)),
    CourseTone(Color(0xFFEAE0C9), Color(0xFFB39A62), Color(0xFF241F1A)),
    CourseTone(Color(0xFFDCD6E6), Color(0xFF8B7FA8), Color(0xFF241F1A)),
)

// ── 预设调色板 ──

val IceBlueLightPalette = AppPalette(
    isDark = false,
    // 画布带一点点蓝调而非死灰，让纯白卡片浮起来
    canvas = Color(0xFFF2F6FD),
    surface = Color(0xFFFFFFFF),
    surfaceMuted = Color(0xFFE9EFF8),
    navBarSurface = Color(0xFFFFFFFF),
    // 墨色不用纯黑：深石板蓝比 #111827 更柔、且与蓝调更协调
    inkPrimary = Color(0xFF16202E),
    inkSecondary = Color(0xFF4A5768),
    inkTertiary = Color(0xFF8A97A8),
    inkDisabled = Color(0xFFC3CCD9),
    dividerLine = Color(0xFFE2EAF5),
    rowLine = Color(0xFFEAF0F8),
    coralSoft = Color(0xFFDBEAFE),
    // coral 语义已改为"预警/失败"，与 semanticBlue 分离。旧值 #3B82F6 是蓝色，
    // 却被用在错误提示上，属于语义错配（错误显示成蓝色）。
    coral = Color(0xFFE2563F),
    coralDeep = Color(0xFFC2412A),
    semanticBlue = Color(0xFF2563EB),
    nextCourseFill = Color(0xFFE6EFFD),
    pastCourseFill = Color(0xFFEFF3F9),
    inactiveCourseFill = Color(0xFFEDF1F7),
    inactiveCourseText = Color(0xFF8A97A8),
    todayBadge = Color(0xFF2563EB),
    onTodayBadge = Color(0xFFFFFFFF),
    todayColumnTint = Color(0xFFEBF3FF),
    heroStart = Color(0xFF2563EB),
    heroEnd = Color(0xFF5B93F8),
    heroOnBg = Color(0xFFFFFFFF),
    urgentFill = Color(0xFFFDE8E4),
    urgentText = Color(0xFFD1442B),
    missingFieldBackground = Color(0xFFFEF4D6),
    missingFieldBorder = Color(0xFFC98A0E),
    errorRed = Color(0xFFD93B30),
    shadowSoft = Color(0x0F0F172A),
    shadowStrong = Color(0x1F0F172A),
    courseTones = IceLightCourseTones,
)

val IceBlueDarkPalette = AppPalette(
    isDark = true,
    canvas = Color(0xFF0D131F),
    surface = Color(0xFF161F30),
    surfaceMuted = Color(0xFF202B3F),
    navBarSurface = Color(0xFF121A28),
    inkPrimary = Color(0xFFF1F5F9),
    inkSecondary = Color(0xFFA8B3C5),
    inkTertiary = Color(0xFF738096),
    inkDisabled = Color(0xFF475569),
    dividerLine = Color(0xFF243044),
    rowLine = Color(0xFF1C2638),
    coralSoft = Color(0xFF3A211C),
    // 深色下 coral 是暖橙红，用于"失败/警告"；不能与 semanticBlue 同色（旧值都是 #60A5FA）
    coral = Color(0xFFFF8A73),
    coralDeep = Color(0xFFFFA894),
    semanticBlue = Color(0xFF60A5FA),
    nextCourseFill = Color(0xFF1C304E),
    pastCourseFill = Color(0xFF1A2231),
    inactiveCourseFill = Color(0xFF1E2636),
    inactiveCourseText = Color(0xFF738096),
    todayBadge = Color(0xFF3B82F6),
    onTodayBadge = Color(0xFFFFFFFF),
    todayColumnTint = Color(0xFF142136),
    heroStart = Color(0xFF1D4ED8),
    heroEnd = Color(0xFF2563EB),
    heroOnBg = Color(0xFFFFFFFF),
    urgentFill = Color(0xFF451A1A),
    urgentText = Color(0xFFFCA5A5),
    missingFieldBackground = Color(0xFF3D2E14),
    missingFieldBorder = Color(0xFFF59E0B),
    errorRed = Color(0xFFF87171),
    shadowSoft = Color(0x33000000),
    shadowStrong = Color(0x55000000),
    courseTones = IceDarkCourseTones,
)

val WarmCreamLightPalette = AppPalette(
    isDark = false,
    canvas = Color(0xFFFBF4E7),
    surface = Color(0xFFFFFDF4),
    surfaceMuted = Color(0xFFE5E1D8),
    navBarSurface = Color(0xFFF8F1E0),
    inkPrimary = Color(0xFF241F1A),
    inkSecondary = Color(0xFF6B6259),
    inkTertiary = Color(0xFF8A8075),
    inkDisabled = Color(0xFFB3AA9E),
    dividerLine = Color(0xFFE8DFCC),
    rowLine = Color(0xFFEFE7D6),
    coralSoft = Color(0xFFF7CFC5),
    coral = Color(0xFFE8836F),
    coralDeep = Color(0xFFB85A45),
    semanticBlue = Color(0xFF35618C),
    nextCourseFill = Color(0xFFCFDEEA),
    pastCourseFill = Color(0xFFE5E1D8),
    inactiveCourseFill = Color(0xFFE5E1D8),
    inactiveCourseText = Color(0xFF6B6259),
    todayBadge = Color(0xFFB85A45),
    onTodayBadge = Color(0xFFFFFDF4),
    todayColumnTint = Color(0xFFF5EBD8),
    heroStart = Color(0xFFB85A45),
    heroEnd = Color(0xFFE07A5F),
    heroOnBg = Color(0xFFFFFDF4),
    urgentFill = Color(0xFFF7CFC5),
    urgentText = Color(0xFFA8412F),
    missingFieldBackground = Color(0xFFF6E3B8),
    missingFieldBorder = Color(0xFFB98A22),
    errorRed = Color(0xFFA8412F),
    shadowSoft = Color(0x1A5A4A38),
    shadowStrong = Color(0x2E5A4A38),
    courseTones = WarmLightCourseTones,
)

val WarmCreamDarkPalette = AppPalette(
    isDark = true,
    canvas = Color(0xFF1A1612),
    surface = Color(0xFF26201B),
    surfaceMuted = Color(0xFF332B24),
    navBarSurface = Color(0xFF211C17),
    inkPrimary = Color(0xFFF5EFE6),
    inkSecondary = Color(0xFFC0B6A8),
    inkTertiary = Color(0xFF8E8477),
    inkDisabled = Color(0xFF5D544A),
    dividerLine = Color(0xFF383028),
    rowLine = Color(0xFF2E2720),
    coralSoft = Color(0xFF4A2B24),
    coral = Color(0xFFE8836F),
    coralDeep = Color(0xFFF2A493),
    semanticBlue = Color(0xFF7CA7D1),
    nextCourseFill = Color(0xFF243447),
    pastCourseFill = Color(0xFF2B251F),
    inactiveCourseFill = Color(0xFF2E2822),
    inactiveCourseText = Color(0xFF8E8477),
    todayBadge = Color(0xFFE07A5F),
    onTodayBadge = Color(0xFF1A1612),
    todayColumnTint = Color(0xFF262018),
    heroStart = Color(0xFF9E4B39),
    heroEnd = Color(0xFFC46853),
    heroOnBg = Color(0xFFFFFDF4),
    urgentFill = Color(0xFF4A2420),
    urgentText = Color(0xFFFCA5A5),
    missingFieldBackground = Color(0xFF3F3118),
    missingFieldBorder = Color(0xFFD9A23A),
    errorRed = Color(0xFFF07F6B),
    shadowSoft = Color(0x33000000),
    shadowStrong = Color(0x55000000),
    courseTones = IceDarkCourseTones,
)

/** 全局实时调色板状态：被任何 Composable 读取时自动触发响应式换肤。 */
internal val ActivePaletteState = mutableStateOf(IceBlueLightPalette)

val ActivePalette: AppPalette get() = ActivePaletteState.value

// ── 全站兼容的响应式颜色 Token ──

val Canvas: Color get() = ActivePalette.canvas
val Surface: Color get() = ActivePalette.surface
val SurfaceMuted: Color get() = ActivePalette.surfaceMuted
val NavBarSurface: Color get() = ActivePalette.navBarSurface

val InkPrimary: Color get() = ActivePalette.inkPrimary
val InkSecondary: Color get() = ActivePalette.inkSecondary
val InkTertiary: Color get() = ActivePalette.inkTertiary
val InkDisabled: Color get() = ActivePalette.inkDisabled

val DividerLine: Color get() = ActivePalette.dividerLine
val RowLine: Color get() = ActivePalette.rowLine

val CoralSoft: Color get() = ActivePalette.coralSoft
val Coral: Color get() = ActivePalette.coral
val CoralDeep: Color get() = ActivePalette.coralDeep

val SemanticBlue: Color get() = ActivePalette.semanticBlue
val NextCourseFill: Color get() = ActivePalette.nextCourseFill
val PastCourseFill: Color get() = ActivePalette.pastCourseFill

val InactiveCourseFill: Color get() = ActivePalette.inactiveCourseFill
val InactiveCourseText: Color get() = ActivePalette.inactiveCourseText

val TodayBadge: Color get() = ActivePalette.todayBadge
val OnTodayBadge: Color get() = ActivePalette.onTodayBadge
val TodayColumnTint: Color get() = ActivePalette.todayColumnTint

val HeroStart: Color get() = ActivePalette.heroStart
val HeroEnd: Color get() = ActivePalette.heroEnd
val HeroOnBg: Color get() = ActivePalette.heroOnBg

val UrgentFill: Color get() = ActivePalette.urgentFill
val UrgentText: Color get() = ActivePalette.urgentText

val MissingFieldBackground: Color get() = ActivePalette.missingFieldBackground
val MissingFieldBorder: Color get() = ActivePalette.missingFieldBorder
val ErrorRed: Color get() = ActivePalette.errorRed

val CourseTones: List<CourseTone> get() = ActivePalette.courseTones

data class RecommendedColor(val name: String, val argb: Int)

val RecommendedHighlightColors = listOf(
    RecommendedColor("DeepSeek 蓝", 0xFF4D6BFE.toInt()),
    RecommendedColor("Claude 橙", 0xFFD97757.toInt()),
    RecommendedColor("雾粉", 0xFFF0D5E0.toInt()),
)

fun courseTone(name: String, customColor: Int? = null): CourseTone {
    if (customColor != null) {
        val fill = Color(customColor)
        return CourseTone(fill, barFor(fill), onFillFor(fill))
    }
    val tones = CourseTones
    return tones[Math.floorMod(name.hashCode(), tones.size)]
}

fun courseTone(course: Course): CourseTone = courseTone(course.name, course.customColor)

private fun barFor(fill: Color): Color = Color(
    red = (fill.red * 0.55f).coerceIn(0f, 1f),
    green = (fill.green * 0.55f).coerceIn(0f, 1f),
    blue = (fill.blue * 0.55f).coerceIn(0f, 1f),
    alpha = 1f,
)

private fun onFillFor(fill: Color): Color {
    val darkInk = Color(0xFF111827)
    return if (contrastRatio(fill, Color.White) > contrastRatio(fill, darkInk)) {
        Color.White
    } else {
        InkPrimary
    }
}

private fun contrastRatio(a: Color, b: Color): Float {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

private fun relativeLuminance(color: Color): Float {
    fun channel(value: Float): Float =
        if (value <= 0.04045f) {
            value / 12.92f
        } else {
            Math.pow(((value + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        }
    return 0.2126f * channel(color.red) +
        0.7152f * channel(color.green) +
        0.0722f * channel(color.blue)
}
