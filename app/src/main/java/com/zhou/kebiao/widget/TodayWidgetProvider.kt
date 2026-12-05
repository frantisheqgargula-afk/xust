package com.zhou.kebiao.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.zhou.kebiao.MainActivity
import com.zhou.kebiao.R
import com.zhou.kebiao.data.TimetableStore
import com.zhou.kebiao.data.defaultTimetable
import com.zhou.kebiao.data.normalized
import com.zhou.kebiao.ui.TAB_TODAY
import java.io.File

/**
 * 桌面小组件 1：西科今日课表（支持尺寸缩放、自动高亮下一节课与深浅色自适应）。
 */
class TodayWidgetProvider : AppWidgetProvider() {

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

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        updateWidget(context, appWidgetManager, appWidgetId)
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
            val snapshot = WidgetSnapshotBuilder.buildToday(timetable)

            val views = RemoteViews(context.packageName, R.layout.widget_today)
            views.setTextViewText(R.id.widget_today_date, snapshot.headerDate)
            views.setTextViewText(R.id.widget_today_week, snapshot.weekBadge)

            val openIntent = PendingIntent.getActivity(
                context,
                101,
                Intent(context, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_TODAY)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_today_root, openIntent)

            val refreshIntent = PendingIntent.getBroadcast(
                context,
                102,
                Intent(context, WidgetUpdateReceiver::class.java).setAction(WidgetRefresher.ACTION_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_today_refresh, refreshIntent)

            views.removeAllViews(R.id.widget_course_container)

            val primaryColor = ContextCompat.getColor(context, R.color.widget_text_primary)
            val secondaryColor = ContextCompat.getColor(context, R.color.widget_text_secondary)
            val tertiaryColor = ContextCompat.getColor(context, R.color.widget_text_tertiary)
            val blueTextColor = ContextCompat.getColor(context, R.color.widget_pill_blue_text)

            if (snapshot.emptyMessage != null) {
                views.setViewVisibility(R.id.widget_today_empty, View.VISIBLE)
                views.setTextViewText(R.id.widget_today_empty, snapshot.emptyMessage)
                views.setViewVisibility(R.id.widget_course_container, View.GONE)
                views.setViewVisibility(R.id.widget_today_more, View.GONE)
            } else {
                views.setViewVisibility(R.id.widget_today_empty, View.GONE)
                views.setViewVisibility(R.id.widget_course_container, View.VISIBLE)

                val minHeight = manager.getAppWidgetOptions(appWidgetId)
                    .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 160)
                val maxRows = when {
                    minHeight < 130 -> 2
                    minHeight < 210 -> 3
                    minHeight < 290 -> 4
                    else -> 6
                }

                val all = snapshot.courses
                val visible = if (all.size <= maxRows) {
                    all
                } else {
                    val startIdx = all.indexOfFirst { !it.isEnded }.let { idx ->
                        if (idx == -1) (all.size - maxRows).coerceAtLeast(0)
                        else idx.coerceAtMost(all.size - maxRows)
                    }
                    all.subList(startIdx, startIdx + maxRows)
                }

                for (row in visible) {
                    val rowView = RemoteViews(context.packageName, R.layout.widget_today_row)
                    rowView.setTextViewText(R.id.widget_row_name, row.name)
                    rowView.setTextViewText(R.id.widget_row_meta, "${row.timeRange} · @${row.location}")

                    val bgRes = when {
                        row.isNext -> R.drawable.widget_row_bg_next
                        row.isEnded -> R.drawable.widget_row_bg_ended
                        else -> R.drawable.widget_row_bg_normal
                    }
                    val barRes = when {
                        row.isNext -> R.drawable.widget_bar_blue
                        row.isEnded -> R.drawable.widget_bar_muted
                        else -> R.drawable.widget_bar_coral
                    }
                    rowView.setInt(R.id.widget_row_root, "setBackgroundResource", bgRes)
                    rowView.setImageViewResource(R.id.widget_row_bar, barRes)

                    rowView.setTextColor(R.id.widget_row_name, if (row.isEnded) tertiaryColor else primaryColor)
                    rowView.setTextColor(R.id.widget_row_meta, if (row.isEnded) tertiaryColor else secondaryColor)

                    if (row.isNext) {
                        rowView.setViewVisibility(R.id.widget_row_tag, View.VISIBLE)
                        rowView.setTextViewText(R.id.widget_row_tag, if (row.isOngoing) "上课中" else "下一节")
                        rowView.setTextColor(R.id.widget_row_tag, blueTextColor)
                    } else if (row.isEnded) {
                        rowView.setViewVisibility(R.id.widget_row_tag, View.VISIBLE)
                        rowView.setTextViewText(R.id.widget_row_tag, "已结束")
                        rowView.setTextColor(R.id.widget_row_tag, tertiaryColor)
                    } else {
                        rowView.setViewVisibility(R.id.widget_row_tag, View.GONE)
                    }

                    views.addView(R.id.widget_course_container, rowView)
                }

                val hidden = all.size - visible.size
                if (hidden > 0) {
                    views.setViewVisibility(R.id.widget_today_more, View.VISIBLE)
                    views.setTextViewText(R.id.widget_today_more, "还有 $hidden 门课，点击查看全部")
                } else {
                    views.setViewVisibility(R.id.widget_today_more, View.GONE)
                }
            }

            manager.updateAppWidget(appWidgetId, views)
        }
    }
}
