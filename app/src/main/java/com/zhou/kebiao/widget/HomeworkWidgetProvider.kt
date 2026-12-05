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
import com.zhou.kebiao.chaoxing.ChaoxingStore
import com.zhou.kebiao.ui.TAB_ACADEMIC
import com.zhou.kebiao.ui.academic.ACADEMIC_SUB_CHAOXING
import java.io.File

/**
 * 桌面小组件 3：西科学习通作业（展示待交作业与截止倒计时，深浅色自适应）。
 */
class HomeworkWidgetProvider : AppWidgetProvider() {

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
            val saved = ChaoxingStore(File(context.filesDir, "chaoxing_state.json")).load()
            val snapshot = WidgetSnapshotBuilder.buildHomework(saved)

            val views = RemoteViews(context.packageName, R.layout.widget_homework)
            views.setTextViewText(R.id.widget_hw_sub, snapshot.subtitle)
            views.setTextViewText(R.id.widget_hw_badge, snapshot.countBadge)

            val badgeBg = if (snapshot.hasUrgent) R.drawable.widget_pill_coral else R.drawable.widget_pill_blue
            val badgeTextColor = ContextCompat.getColor(
                context,
                if (snapshot.hasUrgent) R.color.widget_pill_coral_text else R.color.widget_pill_blue_text,
            )
            views.setInt(R.id.widget_hw_badge, "setBackgroundResource", badgeBg)
            views.setTextColor(R.id.widget_hw_badge, badgeTextColor)

            val openIntent = PendingIntent.getActivity(
                context,
                301,
                Intent(context, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_ACADEMIC)
                    putExtra(MainActivity.EXTRA_ACADEMIC_SUBTAB, ACADEMIC_SUB_CHAOXING)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_hw_root, openIntent)

            val refreshIntent = PendingIntent.getBroadcast(
                context,
                302,
                Intent(context, WidgetUpdateReceiver::class.java).setAction(WidgetRefresher.ACTION_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_hw_refresh, refreshIntent)

            views.removeAllViews(R.id.widget_hw_container)

            val primaryColor = ContextCompat.getColor(context, R.color.widget_text_primary)
            val secondaryColor = ContextCompat.getColor(context, R.color.widget_text_secondary)
            val blueTextColor = ContextCompat.getColor(context, R.color.widget_pill_blue_text)
            val coralTextColor = ContextCompat.getColor(context, R.color.widget_pill_coral_text)

            if (snapshot.emptyMessage != null) {
                views.setViewVisibility(R.id.widget_hw_empty, View.VISIBLE)
                views.setTextViewText(R.id.widget_hw_empty, snapshot.emptyMessage)
                views.setViewVisibility(R.id.widget_hw_container, View.GONE)
                views.setViewVisibility(R.id.widget_hw_more, View.GONE)
            } else {
                views.setViewVisibility(R.id.widget_hw_empty, View.GONE)
                views.setViewVisibility(R.id.widget_hw_container, View.VISIBLE)

                val minHeight = manager.getAppWidgetOptions(appWidgetId)
                    .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 160)
                val maxRows = when {
                    minHeight < 130 -> 2
                    minHeight < 210 -> 3
                    minHeight < 290 -> 4
                    else -> 5
                }

                val visible = snapshot.rows.take(maxRows)
                for (row in visible) {
                    val rowView = RemoteViews(context.packageName, R.layout.widget_today_row)
                    rowView.setTextViewText(R.id.widget_row_name, row.title)
                    rowView.setTextViewText(R.id.widget_row_meta, row.courseAndDeadline)

                    val bgRes = if (row.isUrgent) R.drawable.widget_row_bg_next else R.drawable.widget_row_bg_normal
                    val barRes = when {
                        row.isUrgent -> R.drawable.widget_bar_coral
                        else -> R.drawable.widget_bar_blue
                    }
                    rowView.setInt(R.id.widget_row_root, "setBackgroundResource", bgRes)
                    rowView.setImageViewResource(R.id.widget_row_bar, barRes)
                    rowView.setTextColor(R.id.widget_row_name, primaryColor)
                    rowView.setTextColor(R.id.widget_row_meta, secondaryColor)

                    rowView.setViewVisibility(R.id.widget_row_tag, View.VISIBLE)
                    rowView.setTextViewText(R.id.widget_row_tag, row.badge)
                    rowView.setTextColor(R.id.widget_row_tag, if (row.isUrgent) coralTextColor else blueTextColor)

                    views.addView(R.id.widget_hw_container, rowView)
                }

                val hidden = snapshot.rows.size - visible.size
                if (hidden > 0) {
                    views.setViewVisibility(R.id.widget_hw_more, View.VISIBLE)
                    views.setTextViewText(R.id.widget_hw_more, "还有 $hidden 项待交作业，点击查看全部")
                } else {
                    views.setViewVisibility(R.id.widget_hw_more, View.GONE)
                }
            }

            manager.updateAppWidget(appWidgetId, views)
        }
    }
}
