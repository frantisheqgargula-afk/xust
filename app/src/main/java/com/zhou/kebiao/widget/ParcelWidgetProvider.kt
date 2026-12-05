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
import com.zhou.kebiao.life.LIFE_TAB_PARCEL
import com.zhou.kebiao.life.parcel.ParcelStore
import com.zhou.kebiao.life.parcel.ParcelSystemBridge
import com.zhou.kebiao.ui.TAB_LIFE

/**
 * 桌面小组件 4：西科取件码（展示待取快递与驿站，点击直达身份码与取件码清单，自动适配深浅色）。
 */
class ParcelWidgetProvider : AppWidgetProvider() {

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
            val saved = ParcelStore(ParcelSystemBridge.storeFile(context)).load()
            val snapshot = WidgetSnapshotBuilder.buildParcel(saved)

            val views = RemoteViews(context.packageName, R.layout.widget_parcel)
            views.setTextViewText(R.id.widget_parcel_sub, snapshot.subtitle)
            views.setTextViewText(R.id.widget_parcel_badge, snapshot.countBadge)

            val badgeBg = if (snapshot.hasPending) R.drawable.widget_pill_coral else R.drawable.widget_pill_blue
            val badgeTextColor = ContextCompat.getColor(
                context,
                if (snapshot.hasPending) R.color.widget_pill_coral_text else R.color.widget_pill_blue_text,
            )
            views.setInt(R.id.widget_parcel_badge, "setBackgroundResource", badgeBg)
            views.setTextColor(R.id.widget_parcel_badge, badgeTextColor)

            val openIntent = PendingIntent.getActivity(
                context,
                401,
                Intent(context, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_LIFE)
                    putExtra(MainActivity.EXTRA_LIFE_SUBTAB, LIFE_TAB_PARCEL)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_parcel_root, openIntent)

            val refreshIntent = PendingIntent.getBroadcast(
                context,
                402,
                Intent(context, WidgetUpdateReceiver::class.java).setAction(WidgetRefresher.ACTION_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_parcel_refresh, refreshIntent)

            views.removeAllViews(R.id.widget_parcel_container)

            val primaryColor = ContextCompat.getColor(context, R.color.widget_text_primary)
            val secondaryColor = ContextCompat.getColor(context, R.color.widget_text_secondary)
            val blueTextColor = ContextCompat.getColor(context, R.color.widget_pill_blue_text)

            if (snapshot.emptyMessage != null) {
                views.setViewVisibility(R.id.widget_parcel_empty, View.VISIBLE)
                views.setTextViewText(R.id.widget_parcel_empty, snapshot.emptyMessage)
                views.setViewVisibility(R.id.widget_parcel_container, View.GONE)
                views.setViewVisibility(R.id.widget_parcel_more, View.GONE)
            } else {
                views.setViewVisibility(R.id.widget_parcel_empty, View.GONE)
                views.setViewVisibility(R.id.widget_parcel_container, View.VISIBLE)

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
                    rowView.setTextViewText(R.id.widget_row_name, row.code)
                    rowView.setTextViewText(R.id.widget_row_meta, row.stationAndMeta)

                    rowView.setInt(R.id.widget_row_root, "setBackgroundResource", R.drawable.widget_row_bg_next)
                    rowView.setImageViewResource(R.id.widget_row_bar, R.drawable.widget_bar_blue)
                    rowView.setTextColor(R.id.widget_row_name, primaryColor)
                    rowView.setTextColor(R.id.widget_row_meta, secondaryColor)

                    rowView.setViewVisibility(R.id.widget_row_tag, View.VISIBLE)
                    rowView.setTextViewText(R.id.widget_row_tag, row.platformHint)
                    rowView.setTextColor(R.id.widget_row_tag, blueTextColor)

                    views.addView(R.id.widget_parcel_container, rowView)
                }

                val hidden = snapshot.rows.size - visible.size
                if (hidden > 0) {
                    views.setViewVisibility(R.id.widget_parcel_more, View.VISIBLE)
                    views.setTextViewText(R.id.widget_parcel_more, "还有 $hidden 件待取，点此查看与亮码")
                } else {
                    views.setViewVisibility(R.id.widget_parcel_more, View.GONE)
                }
            }

            manager.updateAppWidget(appWidgetId, views)
        }
    }
}
