package com.zhou.kebiao.ui.week

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zhou.kebiao.data.Course
import com.zhou.kebiao.data.PeriodTime
import com.zhou.kebiao.data.Timetable
import com.zhou.kebiao.data.endOf
import com.zhou.kebiao.data.isActiveIn
import com.zhou.kebiao.data.startOf
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.theme.InactiveCourseFill
import com.zhou.kebiao.ui.theme.InactiveCourseText
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.RadiusChip
import com.zhou.kebiao.ui.theme.RowLine
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.TextMicro
import com.zhou.kebiao.ui.theme.TextMicroStrong
import com.zhou.kebiao.ui.theme.TodayColumnTint
import com.zhou.kebiao.ui.theme.courseTone

/** 网格有 11 节。 */
const val PERIOD_COUNT = 11

/** 左侧时间栏宽度。 */
val TIME_COLUMN_WIDTH = 38.dp

/**
 * 现代圆角课表网格：
 * - 支持「隐藏非本周课程」（[hideInactive]）
 * - 支持高亮当天所在列（[todayDayOfWeek]）
 * - 支持配合壁纸调节卡片不透明度（[cardAlpha]）
 */
@Composable
fun WeekGrid(
    timetable: Timetable,
    week: Int,
    rowHeight: Dp,
    hideInactive: Boolean,
    todayDayOfWeek: Int?,
    cardAlpha: Float,
    onSlotClick: (Slot) -> Unit,
    onEmptyCellClick: (day: Int, period: Int) -> Unit,
    onPeriodClick: (period: Int) -> Unit,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 0.dp,
) {
    val slots = remember(timetable.courses, week, hideInactive) {
        buildSlots(timetable.courses, week, hideInactive = hideInactive)
    }
    val gridLineColor = RowLine

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(scrollState),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    for (i in 1..PERIOD_COUNT) {
                        val y = rowHeight.toPx() * i
                        drawLine(gridLineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    }
                }
        ) {
            TimeColumn(timetable.periods, rowHeight, onPeriodClick)
            for (day in 1..7) {
                DayColumn(
                    modifier = Modifier.weight(1f),
                    day = day,
                    isTodayColumn = todayDayOfWeek == day,
                    week = week,
                    timetable = timetable,
                    slots = slots,
                    rowHeight = rowHeight,
                    cardAlpha = cardAlpha,
                    onSlotClick = onSlotClick,
                    onEmptyCellClick = onEmptyCellClick,
                )
            }
        }
        if (bottomPadding > 0.dp) {
            Spacer(Modifier.height(bottomPadding))
        }
    }
}

@Composable
private fun TimeColumn(
    periods: List<PeriodTime>,
    rowHeight: Dp,
    onPeriodClick: (Int) -> Unit,
) {
    Column(Modifier.width(TIME_COLUMN_WIDTH)) {
        for (period in 1..PERIOD_COUNT) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .clickable { onPeriodClick(period) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Line("$period", bold = true, color = InkPrimary)
                Line(periods.startOf(period)?.let(::hhmm) ?: "—", color = InkSecondary)
                Line(periods.endOf(period)?.let(::hhmm) ?: "—", color = InkSecondary)
            }
        }
    }
}

@Composable
private fun Line(text: String, bold: Boolean = false, color: Color) {
    Text(
        text = text,
        style = if (bold) TextMicroStrong else TextMicro,
        color = color,
        maxLines = 1,
    )
}

@Composable
private fun DayColumn(
    modifier: Modifier,
    day: Int,
    isTodayColumn: Boolean,
    week: Int,
    timetable: Timetable,
    slots: Map<Pair<Int, Int>, Slot>,
    rowHeight: Dp,
    cardAlpha: Float,
    onSlotClick: (Slot) -> Unit,
    onEmptyCellClick: (Int, Int) -> Unit,
) {
    val columnBg = if (isTodayColumn) TodayColumnTint.copy(alpha = 0.55f) else Color.Transparent

    Box(
        modifier
            .height(rowHeight * PERIOD_COUNT)
            .background(columnBg)
    ) {
        Column(Modifier.fillMaxSize()) {
            for (period in 1..PERIOD_COUNT) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .clickable { onEmptyCellClick(day, period) }
                )
            }
        }

        slots.values
            .filter { it.dayOfWeek == day }
            .forEach { slot ->
                SlotCard(
                    course = timetable.courses[slot.representative],
                    slot = slot,
                    week = week,
                    cardAlpha = cardAlpha,
                    onClick = { onSlotClick(slot) },
                    modifier = Modifier
                        .offset(y = rowHeight * (slot.startPeriod - 1))
                        .fillMaxWidth()
                        .height(rowHeight * (slot.endPeriod - slot.startPeriod + 1))
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                )
            }
    }
}

@Composable
private fun SlotCard(
    course: Course,
    slot: Slot,
    week: Int,
    cardAlpha: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tone = courseTone(course)
    val active = course.isActiveIn(week)
    val fill = (if (active) tone.fill else InactiveCourseFill).copy(alpha = cardAlpha)
    val borderColor = if (active) tone.bar.copy(alpha = 0.30f) else Color.Transparent
    val contentColor = if (active) tone.onFill else InactiveCourseText
    val (name, symbol) = splitTypeSymbol(course.name)
    val sub = buildString {
        append(symbol)
        if (course.location.isNotBlank()) append("@").append(course.location)
    }

    val shape = RoundedCornerShape(RadiusChip)

    /*
     * H：无障碍语义。
     *
     * 课表格子是完全自绘的（文字画在 Box 里，没有任何可读节点），
     * TalkBack 原本只会念"按钮"，用户无从知道是哪门课。
     * 这里把课程名、地点、节次、当前周是否上课一次性描述出来。
     */
    val a11yLabel = buildString {
        append(course.name)
        if (course.location.isNotBlank()) append("，地点 ${course.location}")
        append("，第 ${slot.startPeriod}${if (slot.endPeriod > slot.startPeriod) "到${slot.endPeriod}" else ""} 节")
        if (!active) append("，本周不上")
    }

    Box(
        modifier = modifier
            .semantics {
                contentDescription = a11yLabel
                role = Role.Button
            }
            .bouncyClick(pressedScale = 0.95f, onClick = onClick)
            .clip(shape)
            .background(fill)
            .border(width = 0.75.dp, color = borderColor, shape = shape),
    ) {
        Row(Modifier.fillMaxSize().height(IntrinsicSize.Min)) {
            if (active) {
                Box(
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(tone.bar)
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                if (!active) {
                    Text("非本周", style = TextMicro, color = InactiveCourseText, maxLines = 1)
                    Spacer(Modifier.height(1.dp))
                }
                Text(
                    text = name,
                    style = TextMicroStrong,
                    color = contentColor,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sub.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = sub,
                        style = TextMicro,
                        color = contentColor.copy(alpha = 0.85f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (slot.courseIndexes.size > 1) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(SemanticBlue)
                    .padding(horizontal = 4.dp, vertical = 0.5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("${slot.courseIndexes.size}", style = TextMicro, color = Color.White)
            }
        }
    }
}
