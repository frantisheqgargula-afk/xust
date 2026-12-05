package com.zhou.kebiao.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private const val TABULAR = "tnum"

/** 页面主标题：今天、成绩与绩点、考试安排。 */
val TextPageTitle = TextStyle(
    fontSize = 24.sp,
    lineHeight = 30.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = TABULAR,
)

/** 分区标题、弹窗标题、周次标题。 */
val TextTitle = TextStyle(
    fontSize = 17.sp,
    lineHeight = 23.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = TABULAR,
)

/** 弹窗正文。 */
val TextBody = TextStyle(
    fontSize = 14.sp,
    lineHeight = 20.sp,
    fontWeight = FontWeight.Normal,
)

/** 列表主行：课名、成绩名、设置项名。 */
val TextItem = TextStyle(
    fontSize = 14.sp,
    lineHeight = 19.sp,
    fontWeight = FontWeight.SemiBold,
)

/** 弹窗次文、设置值、日期数字。 */
val TextBodySmall = TextStyle(
    fontSize = 13.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.Normal,
    fontFeatureSettings = TABULAR,
)

/** 说明、次要行、副标题、导航栏标签。 */
val TextCaption = TextStyle(
    fontSize = 12.sp,
    lineHeight = 16.sp,
    fontWeight = FontWeight.Normal,
    fontFeatureSettings = TABULAR,
)

/** 课表网格次要文字（地点、时间栏）。 */
val TextMicro = TextStyle(
    fontSize = 9.5.sp,
    lineHeight = 12.5.sp,
    fontWeight = FontWeight.Normal,
    fontFeatureSettings = TABULAR,
)

/** 课表网格课名，清晰醒目。 */
val TextMicroStrong = TextStyle(
    fontSize = 10.5.sp,
    lineHeight = 13.5.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = TABULAR,
)

val Typography = Typography(
    titleLarge = TextPageTitle,
    titleMedium = TextTitle,
    bodyLarge = TextBody,
    bodyMedium = TextItem,
    bodySmall = TextCaption,
    labelLarge = TextItem,
    labelMedium = TextCaption,
    labelSmall = TextMicro,
)
