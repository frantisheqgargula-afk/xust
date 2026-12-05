package com.zhou.kebiao.ui.week

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhou.kebiao.data.Timetable
import com.zhou.kebiao.data.newCoursePrefill
import com.zhou.kebiao.data.weekStartDate
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.theme.ActivePalette
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.CoralSoft
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.OnTodayBadge
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextTitle
import com.zhou.kebiao.ui.theme.TodayBadge
import java.time.LocalDate

private const val SWIPE_THRESHOLD = 80f
private const val WEEK_FADE_MS = 220

@Composable
fun WeekScreen(state: AppState, onRequestImport: () -> Unit) {
    var edit by remember { mutableStateOf<EditRequest?>(null) }
    var periodToEdit by remember { mutableStateOf<Int?>(null) }
    var showOtherCourses by remember { mutableStateOf(false) }

    val timetable = state.timetable
    val week = state.currentWeek
    val todayWeek = state.todayWeek
    val gridScroll = rememberScrollState()

    LaunchedEffect(state.wallpaperRevision) {
        state.loadWallpaperIfNeeded()
    }
    val wallpaperBitmap = state.cachedWallpaperBitmap

    val hasWallpaper = wallpaperBitmap != null
    val cardAlpha = if (hasWallpaper) state.cardOpacityPercent / 100f else 1f
    val today = LocalDate.now()
    val todayDayOfWeek = if (week == todayWeek) today.dayOfWeek.value else null

    Box(Modifier.fillMaxSize().background(Canvas)) {
        wallpaperBitmap?.let { bmp ->
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Canvas.copy(alpha = if (ActivePalette.isDark) 0.62f else 0.38f)
                    )
            )
        }

        Column(Modifier.fillMaxSize()) {
            WeekTopBar(
                week = week,
                todayWeek = todayWeek,
                totalWeeks = timetable.totalWeeks,
                semesterName = timetable.semesterName,
                hideInactive = state.hideInactiveCourses,
                hasOtherCourses = timetable.otherCourses.isNotEmpty(),
                translucent = hasWallpaper,
                onPrevious = state::showPreviousWeek,
                onNext = state::showNextWeek,
                onJumpToday = state::jumpToTodayWeek,
                onToggleHideInactive = { state.updateHideInactiveCourses(!state.hideInactiveCourses) },
                onOtherCourses = { showOtherCourses = true },
                onRequestImport = onRequestImport,
            )
            WeekDateHeader(timetable, week, translucent = hasWallpaper)

            AnimatedContent(
                targetState = week,
                transitionSpec = {
                    val forward = targetState > initialState
                    val enter = slideInHorizontally { width -> if (forward) width / 8 else -width / 8 } +
                        fadeIn(tween(WEEK_FADE_MS))
                    val leave = slideOutHorizontally { width -> if (forward) -width / 8 else width / 8 } +
                        fadeOut(tween(WEEK_FADE_MS))
                    enter togetherWith leave
                },
                label = "week",
                modifier = Modifier
                    .weight(1f)
                    .pointerInput(week) {
                        var dragged = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { dragged = 0f },
                            onDragEnd = {
                                when {
                                    dragged <= -SWIPE_THRESHOLD -> state.showNextWeek()
                                    dragged >= SWIPE_THRESHOLD -> state.showPreviousWeek()
                                }
                            },
                        ) { _, dragAmount -> dragged += dragAmount }
                    },
            ) { animatedWeek ->
                WeekGrid(
                    timetable = timetable,
                    week = animatedWeek,
                    rowHeight = state.gridRowHeightDp.dp,
                    hideInactive = state.hideInactiveCourses,
                    todayDayOfWeek = if (animatedWeek == todayWeek) today.dayOfWeek.value else null,
                    cardAlpha = cardAlpha,
                    onSlotClick = { edit = EditRequest.SlotPick(it) },
                    onEmptyCellClick = { day, period ->
                        edit = EditRequest.Form(
                            index = null,
                            initial = newCoursePrefill(
                                day = day,
                                startPeriod = period,
                                endPeriod = period,
                                totalWeeks = timetable.totalWeeks,
                            ),
                        )
                    },
                    onPeriodClick = { periodToEdit = it },
                    scrollState = gridScroll,
                    bottomPadding = LocalBottomBarClearance.current,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    CourseEditHost(
        state = state,
        request = edit,
        onRequestChange = { edit = it },
        week = week,
    )

    periodToEdit?.let { period ->
        PeriodTimeDialog(
            period = period,
            current = state.timetable.periods.firstOrNull { it.period == period },
            onDismiss = { periodToEdit = null },
            onSave = { start, end ->
                state.setPeriodTime(period, start, end)
                periodToEdit = null
            },
        )
    }

    if (showOtherCourses) {
        OtherCoursesDialog(
            otherCourses = timetable.otherCourses,
            onDismiss = { showOtherCourses = false },
        )
    }
}

@Composable
private fun WeekTopBar(
    week: Int,
    todayWeek: Int,
    totalWeeks: Int,
    semesterName: String,
    hideInactive: Boolean,
    hasOtherCourses: Boolean,
    translucent: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onJumpToday: () -> Unit,
    onToggleHideInactive: () -> Unit,
    onOtherCourses: () -> Unit,
    onRequestImport: () -> Unit,
) {
    val barBg = if (translucent) Surface.copy(alpha = 0.85f) else Surface
    val canJumpToday = todayWeek in 1..totalWeeks && week != todayWeek

    Column(Modifier.background(barBg)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .bouncyClick(pressedScale = 0.88f, onClick = onPrevious)
                    .clip(CircleShape)
                    .background(SurfaceMuted),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "上一周",
                    tint = InkSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }

            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "第 $week 周",
                        style = TextTitle,
                        color = InkPrimary,
                    )
                    if (canJumpToday) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "回本周",
                            style = TextCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = SemanticBlue,
                            modifier = Modifier
                                .bouncyClick(pressedScale = 0.92f, onClick = onJumpToday)
                                .clip(RoundedCornerShape(8.dp))
                                .background(NextCourseFill)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = semesterName,
                    style = TextCaption.copy(fontSize = 11.sp),
                    color = InkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .size(30.dp)
                    .bouncyClick(pressedScale = 0.88f, onClick = onNext)
                    .clip(CircleShape)
                    .background(SurfaceMuted),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "下一周",
                    tint = InkSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }

            // 隐藏非本周课程一键切换胶囊
            val toggleBg by animateColorAsState(
                targetValue = if (hideInactive) NextCourseFill else SurfaceMuted,
                animationSpec = tween(160),
                label = "hide_inactive_bg",
            )
            Box(
                modifier = Modifier
                    .bouncyClick(pressedScale = 0.92f, onClick = onToggleHideInactive)
                    .clip(RoundedCornerShape(10.dp))
                    .background(toggleBg)
                    .border(
                        width = 1.dp,
                        color = if (hideInactive) SemanticBlue.copy(alpha = 0.45f) else Color.Transparent,
                        shape = RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            ) {
                Text(
                    text = if (hideInactive) "仅本周" else "全课表",
                    style = TextCaption.copy(
                        fontSize = 11.sp,
                        fontWeight = if (hideInactive) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (hideInactive) SemanticBlue else InkSecondary,
                )
            }

            if (hasOtherCourses) {
                Text(
                    text = "其他",
                    style = TextCaption.copy(fontSize = 11.sp),
                    color = InkSecondary,
                    modifier = Modifier
                        .bouncyClick(pressedScale = 0.92f, onClick = onOtherCourses)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceMuted)
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                )
            }

            Box(
                modifier = Modifier
                    .size(32.dp)
                    .bouncyClick(pressedScale = 0.90f, onClick = onRequestImport)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SemanticBlue),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = "同步或导入课表",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        HorizontalDivider(color = DividerLine, thickness = 0.8.dp)
    }
}

@Composable
private fun WeekDateHeader(timetable: Timetable, week: Int, translucent: Boolean) {
    val monday = timetable.weekStartDate(week)
    val today = LocalDate.now()
    val headerBg = if (translucent) Surface.copy(alpha = 0.82f) else Surface

    Column(Modifier.background(headerBg)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(TIME_COLUMN_WIDTH), contentAlignment = Alignment.Center) {
                Text(
                    text = "${monday.monthValue}月",
                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                    color = InkTertiary,
                )
            }
            for (day in 1..7) {
                val date = monday.plusDays((day - 1).toLong())
                val isToday = date == today
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = if (isToday) {
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(TodayBadge)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        } else {
                            Modifier.padding(vertical = 3.dp)
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = WEEKDAY_SHORT[day - 1],
                            style = TextCaption.copy(fontSize = 11.sp),
                            color = if (isToday) OnTodayBadge else InkSecondary,
                        )
                        Text(
                            text = "${date.dayOfMonth}",
                            style = TextBodySmall.copy(
                                fontSize = 12.sp,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (isToday) OnTodayBadge else InkPrimary,
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = DividerLine, thickness = 0.8.dp)
    }
}
