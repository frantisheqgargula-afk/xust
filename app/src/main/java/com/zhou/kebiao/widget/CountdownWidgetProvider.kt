package com.zhou.kebiao.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.zhou.kebiao.MainActivity
import com.zhou.kebiao.R
import com.zhou.kebiao.data.ExamStore
import com.zhou.kebiao.data.TimetableStore
import com.zhou.kebiao.data.defaultTimetable
import com.zhou.kebiao.data.normalized
import com.zhou.kebiao.ui.TAB_ACADEMIC
import com.zhou.kebiao.ui.TAB_TODAY
import com.zhou.kebiao.ui.academic.ACADEMIC_SUB_EXAMS
import java.io.File

/**
 * 桌面小组件 2：下一节课 + 最近考试倒计时双卡小组件。
 */
class CountdownWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
        WidgetRefresher.scheduleNextTick(context)
    }

    override fun onEnabled(context: Context) {
        WidgetRefresher.scheduleNextTick(context)
    }

    companion object {
        fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val timetable = (TimetableStore(File(context.filesDir, "timetable.json")).load()
                ?: defaultTimetable()).normalized()
            val examSchedule = ExamStore(File(context.filesDir, "exams.json")).load()
            val snapshot = WidgetSnapshotBuilder.buildCountdown(timetable, examSchedule)

            val views = RemoteViews(context.packageName, R.layout.widget_countdown)
            views.setTextViewText(R.id.widget_cd_course_badge, snapshot.courseBadge)
            views.setTextViewText(R.id.widget_cd_course_title, snapshot.courseTitle)
            views.setTextViewText(R.id.widget_cd_course_detail, snapshot.courseDetail)

            views.setTextViewText(R.id.widget_cd_exam_badge, snapshot.examBadge)
            views.setTextViewText(R.id.widget_cd_exam_title, snapshot.examTitle)
            views.setTextViewText(R.id.widget_cd_exam_detail, snapshot.examDetail)

            val todayIntent = PendingIntent.getActivity(
                context,
                201,
                Intent(context, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_TODAY)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val examIntent = PendingIntent.getActivity(
                context,
                202,
                Intent(context, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_ACADEMIC)
                    putExtra(MainActivity.EXTRA_ACADEMIC_SUBTAB, ACADEMIC_SUB_EXAMS)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            views.setOnClickPendingIntent(R.id.widget_next_course_card, todayIntent)
            views.setOnClickPendingIntent(R.id.widget_next_exam_card, examIntent)

            manager.updateAppWidget(appWidgetId, views)
        }
    }
}
