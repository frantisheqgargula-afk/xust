package com.zhou.kebiao.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.zhou.kebiao.data.TimetableStore
import com.zhou.kebiao.data.defaultTimetable
import com.zhou.kebiao.data.normalized
import com.zhou.kebiao.notify.LiveCapsuleNotifier
import java.io.File
import java.time.ZoneId

/**
 * 负责统一刷新全部桌面小组件，并在下课/跨日时间点安排下一次低功耗刷新。
 */
object WidgetRefresher {

    const val ACTION_REFRESH = "com.zhou.kebiao.action.REFRESH_WIDGETS"
    private const val ALARM_REQUEST_CODE = 20_001

    fun refreshAll(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)

        val todayIds = manager.getAppWidgetIds(ComponentName(appContext, TodayWidgetProvider::class.java))
        for (id in todayIds) {
            TodayWidgetProvider.updateWidget(appContext, manager, id)
        }

        val countdownIds = manager.getAppWidgetIds(ComponentName(appContext, CountdownWidgetProvider::class.java))
        for (id in countdownIds) {
            CountdownWidgetProvider.updateWidget(appContext, manager, id)
        }

        val homeworkIds = manager.getAppWidgetIds(ComponentName(appContext, HomeworkWidgetProvider::class.java))
        for (id in homeworkIds) {
            HomeworkWidgetProvider.updateWidget(appContext, manager, id)
        }

        val parcelIds = manager.getAppWidgetIds(ComponentName(appContext, ParcelWidgetProvider::class.java))
        for (id in parcelIds) {
            ParcelWidgetProvider.updateWidget(appContext, manager, id)
        }

        if (todayIds.isNotEmpty() || countdownIds.isNotEmpty() || homeworkIds.isNotEmpty() || parcelIds.isNotEmpty()) {
            scheduleNextTick(appContext)
        }
    }

    fun scheduleNextTick(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val hasAny = manager.getAppWidgetIds(ComponentName(appContext, TodayWidgetProvider::class.java)).isNotEmpty() ||
            manager.getAppWidgetIds(ComponentName(appContext, CountdownWidgetProvider::class.java)).isNotEmpty() ||
            manager.getAppWidgetIds(ComponentName(appContext, HomeworkWidgetProvider::class.java)).isNotEmpty() ||
            manager.getAppWidgetIds(ComponentName(appContext, ParcelWidgetProvider::class.java)).isNotEmpty()
        if (!hasAny) return

        val timetable = (TimetableStore(File(appContext.filesDir, "timetable.json")).load()
            ?: defaultTimetable()).normalized()
        val nextAt = WidgetSnapshotBuilder.nextRefreshTime(timetable)
        val triggerMillis = nextAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(
            appContext,
            ALARM_REQUEST_CODE,
            Intent(appContext, WidgetUpdateReceiver::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        if (canExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC, triggerMillis, pending)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC, triggerMillis, pending)
        }
    }
}

class WidgetUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WidgetRefresher.refreshAll(context)
        LiveCapsuleNotifier.refreshFromDisk(context)
    }
}
