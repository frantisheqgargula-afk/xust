package com.zhou.kebiao.notify

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zhou.kebiao.MainActivity
import com.zhou.kebiao.R
import com.zhou.kebiao.chaoxing.ChaoxingParser
import com.zhou.kebiao.chaoxing.ChaoxingSavedState
import com.zhou.kebiao.chaoxing.HomeworkAlarm
import com.zhou.kebiao.ui.TAB_ACADEMIC
import com.zhou.kebiao.ui.academic.ACADEMIC_SUB_CHAOXING
import java.time.ZonedDateTime

/**
 * 超星学习通作业 DDL 本地定时提醒（截止前 24 小时与 3 小时系统通知）。
 * 与上课提醒分开管理渠道和 requestCode（30_000+），互不干扰。
 */
object HomeworkReminder {

    const val ACTION_REMIND_DDL = "com.zhou.kebiao.action.REMIND_HOMEWORK_DDL"
    const val EXTRA_TITLE = "hw_title"
    const val EXTRA_DETAIL = "hw_detail"
    const val EXTRA_ID = "hw_id"

    private const val CHANNEL_ID = "homework_ddl_reminder"
    private const val SCHEDULER_PREFS = "homework_reminder_scheduler"
    private const val KEY_IDS = "scheduled_hw_ids"
    private const val MAX_ALARMS = 120
    private const val FIRST_ID = 30_000

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "学习通作业 DDL 提醒",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "在学习通作业截止前 24 小时与 3 小时发送系统提醒"
                }
            )
        }
    }

    fun reschedule(context: Context, state: ChaoxingSavedState) {
        cancelAll(context)
        if (!state.ddlReminderEnabled || !state.isLoggedIn) return
        ensureChannel(context)

        val alarms = ChaoxingParser.upcomingHomeworkAlarms(state.homeworks, ZonedDateTime.now())
            .take(MAX_ALARMS)
        if (alarms.isEmpty()) return

        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
        val ids = mutableListOf<Int>()

        alarms.forEachIndexed { offset, alarm ->
            val id = FIRST_ID + offset
            val pending = buildPendingIntent(context, id, alarm)
            val triggerMillis = alarm.triggerAt.toInstant().toEpochMilli()
            if (exact) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
            }
            ids += id
        }
        prefs(context).edit().putString(KEY_IDS, ids.joinToString(",")).apply()
    }

    fun cancelAll(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val p = prefs(context)
        val ids = p.getString(KEY_IDS, null)
            ?.split(',')
            ?.mapNotNull { it.toIntOrNull() }
            .orEmpty()
        ids.forEach { id ->
            manager.cancel(
                PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMIND_DDL),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
        }
        p.edit().remove(KEY_IDS).apply()
    }

    fun showNotification(context: Context, id: Int, title: String, detail: String) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val contentIntent = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_ACADEMIC)
                putExtra(MainActivity.EXTRA_ACADEMIC_SUBTAB, ACADEMIC_SUB_CHAOXING)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // 权限撤销时静默跳过
        }
    }

    private fun buildPendingIntent(context: Context, id: Int, alarm: HomeworkAlarm): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            id,
            Intent(context, ReminderReceiver::class.java).apply {
                action = ACTION_REMIND_DDL
                putExtra(EXTRA_TITLE, alarm.title)
                putExtra(EXTRA_DETAIL, alarm.detail)
                putExtra(EXTRA_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun prefs(context: Context) =
        context.getSharedPreferences(SCHEDULER_PREFS, Context.MODE_PRIVATE)
}
