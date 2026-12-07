package com.zhou.kebiao.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.zhou.kebiao.MainActivity
import com.zhou.kebiao.R
import com.zhou.kebiao.data.Timetable
import com.zhou.kebiao.data.TimetableStore
import com.zhou.kebiao.data.endOf
import com.zhou.kebiao.data.firstMondayDate
import com.zhou.kebiao.data.isActiveIn
import com.zhou.kebiao.data.normalized
import com.zhou.kebiao.data.startOf
import com.zhou.kebiao.data.weekOf
import com.zhou.kebiao.life.LIFE_TAB_UJING
import com.zhou.kebiao.ui.TAB_LIFE
import com.zhou.kebiao.ui.TAB_TODAY
import com.zhou.kebiao.ui.UiPrefs
import java.io.File
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

sealed interface ClassLiveState {
    data class Ongoing(
        val courseName: String,
        val location: String,
        val startEpochMs: Long,
        val endEpochMs: Long,
        val remainMinutes: Int,
        val progressPercent: Int,
    ) : ClassLiveState

    data class Upcoming(
        val courseName: String,
        val location: String,
        val startEpochMs: Long,
        val minutesUntil: Int,
    ) : ClassLiveState

    data object Idle : ClassLiveState
}

/**
 * 计算当前锁屏/今日实况窗状态：
 * - 若当前正在上课：返回课程、地点、下课倒计时时刻与进度百分比；
 * - 若距下一节课不足 [upcomingWindowMinutes] 分钟：返回开课倒计时；
 * - 否则返回 [ClassLiveState.Idle]。
 */
fun computeClassLiveState(
    timetable: Timetable,
    now: ZonedDateTime,
    upcomingWindowMinutes: Int = 90,
): ClassLiveState {
    val firstMonday = timetable.firstMondayDate()
    val today = now.toLocalDate()
    val todayWeek = weekOf(firstMonday, today)
    if (todayWeek !in 1..timetable.totalWeeks) return ClassLiveState.Idle

    val activeToday = timetable.courses
        .filter { it.dayOfWeek == today.dayOfWeek.value && it.isActiveIn(todayWeek) }
        .sortedBy { it.startPeriod }

    var nearestUpcoming: ClassLiveState.Upcoming? = null
    for (course in activeToday) {
        val start = timetable.periods.startOf(course.startPeriod) ?: continue
        val end = timetable.periods.endOf(course.endPeriod) ?: continue
        if (!end.isAfter(start)) continue

        val startZdt = today.atTime(start).atZone(now.zone)
        val endZdt = today.atTime(end).atZone(now.zone)
        val startMs = startZdt.toInstant().toEpochMilli()
        val endMs = endZdt.toInstant().toEpochMilli()
        val nowMs = now.toInstant().toEpochMilli()
        val room = course.location.ifBlank { "教室待定" }

        if (!now.plusSeconds(5).isBefore(startZdt) && now.isBefore(endZdt)) {
            val totalMs = (endMs - startMs).coerceAtLeast(1L)
            val pct = (((nowMs - startMs).coerceAtLeast(0L) * 100L) / totalMs).toInt().coerceIn(0, 100)
            val remMin = ChronoUnit.MINUTES.between(now, endZdt).toInt().coerceAtLeast(1)
            return ClassLiveState.Ongoing(
                courseName = course.name.ifBlank { "当前课程" },
                location = room,
                startEpochMs = startMs,
                endEpochMs = endMs,
                remainMinutes = remMin,
                progressPercent = pct,
            )
        }

        if (startZdt.isAfter(now)) {
            val minsUntil = ChronoUnit.MINUTES.between(now, startZdt).toInt().coerceAtLeast(1)
            if (minsUntil <= upcomingWindowMinutes) {
                if (nearestUpcoming == null || startMs < nearestUpcoming.startEpochMs) {
                    nearestUpcoming = ClassLiveState.Upcoming(
                        courseName = course.name.ifBlank { "下一节课" },
                        location = room,
                        startEpochMs = startMs,
                        minutesUntil = minsUntil,
                    )
                }
            }
        }
    }
    return nearestUpcoming ?: ClassLiveState.Idle
}

/**
 * 计算倒计时通知的系统超时时间（毫秒）：
 * 即使后台闹钟被国产系统省电机制延迟或拦截，通知也会在倒计时归零瞬间由系统自动销毁，
 * 彻底杜绝 Android Chronometer 倒计时越过 00:00 后继续显示负数（如 -1:59:52）。
 */
fun countdownTimeoutMs(targetEpochMs: Long, nowEpochMs: Long): Long =
    (targetEpochMs - nowEpochMs).coerceAtLeast(1_000L)

/** 计算下一次课表实况窗需要更新的时刻（毫秒时间戳），供 AlarmManager 精准刷新。 */
fun nextClassLiveTransitionEpochMs(
    timetable: Timetable,
    now: ZonedDateTime,
    upcomingWindowMinutes: Int = 90,
): Long? {
    val firstMonday = timetable.firstMondayDate()
    val candidates = mutableListOf<Long>()
    val baseDate = now.toLocalDate()
    for (offsetDays in 0..6) {
        val date = baseDate.plusDays(offsetDays.toLong())
        val week = weekOf(firstMonday, date)
        if (week !in 1..timetable.totalWeeks) continue
        val dayCourses = timetable.courses.filter {
            it.dayOfWeek == date.dayOfWeek.value && it.isActiveIn(week)
        }
        for (course in dayCourses) {
            val start = timetable.periods.startOf(course.startPeriod) ?: continue
            val end = timetable.periods.endOf(course.endPeriod) ?: continue
            if (!end.isAfter(start)) continue
            val startZdt = date.atTime(start).atZone(now.zone)
            val endZdt = date.atTime(end).atZone(now.zone)
            val windowOpenZdt = startZdt.minusMinutes(upcomingWindowMinutes.toLong())

            // 所有切换点统一顺延 2 秒，避免 AlarmManager 提前几十毫秒触发时仍落在上一阶段
            listOf(
                windowOpenZdt.plusSeconds(2),
                startZdt.plusSeconds(2),
                endZdt.plusSeconds(2),
            ).forEach { zdt ->
                if (zdt.isAfter(now)) candidates += zdt.toInstant().toEpochMilli()
            }

            // 上课进行中每 5 分钟刷新一次进度条
            if (!now.isBefore(startZdt) && now.isBefore(endZdt)) {
                val nextTick = now.plusMinutes(5)
                if (nextTick.isBefore(endZdt)) {
                    candidates += nextTick.toInstant().toEpochMilli()
                }
            }
        }
        if (candidates.isNotEmpty()) break
    }
    return candidates.minOrNull()
}

/**
 * 锁屏与通知栏常驻实时实况窗（低打扰、锁屏可见、带原生系统倒计时 Chronometer & 进度条）：
 * - 课程实况窗（ID = 2001）：上课中 / 课前 90 分钟倒计时
 * - U净洗衣实况窗（ID = 2002）：洗衣运行中实时剩余倒计时
 */
object LiveCapsuleNotifier {

    const val ACTION_REFRESH_CAPSULE = "com.zhou.kebiao.action.REFRESH_LIVE_CAPSULE"
    private const val CHANNEL_ID = "live_capsule"
    private const val ID_CLASS = 2001
    private const val ID_WASHER = 2002
    private const val REQUEST_REFRESH_ALARM = 50_001

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "上课与洗衣实时实况窗", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "在锁屏和通知栏实时显示下节课、上课进度与 U净洗衣倒计时（静默无铃声）"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
    }

    private fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun refreshClassCapsule(context: Context, timetable: Timetable, enabled: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java)
        cancelRefreshAlarm(context)
        if (!enabled || !canNotify(context)) {
            nm.cancel(ID_CLASS)
            return
        }

        val now = ZonedDateTime.now()
        val nowMs = now.toInstant().toEpochMilli()
        when (val state = computeClassLiveState(timetable, now)) {
            is ClassLiveState.Ongoing -> {
                ensureChannel(context)
                val pi = PendingIntent.getActivity(
                    context,
                    ID_CLASS,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_TODAY)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val builder = Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("上课中 · ${state.courseName}")
                    .setContentText("@${state.location} · 距离下课还有")
                    .setWhen(state.endEpochMs)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setTimeoutAfter(countdownTimeoutMs(state.endEpochMs, nowMs))
                    .setProgress(100, state.progressPercent, false)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setCategory(Notification.CATEGORY_PROGRESS)
                    .setContentIntent(pi)
                applyPromotedOngoing(builder, "${state.remainMinutes}m")
                runCatching { nm.notify(ID_CLASS, builder.build()) }
            }

            is ClassLiveState.Upcoming -> {
                ensureChannel(context)
                val pi = PendingIntent.getActivity(
                    context,
                    ID_CLASS,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_TODAY)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val builder = Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("下节课 · ${state.courseName}")
                    .setContentText("@${state.location} · 距上课倒计时")
                    .setWhen(state.startEpochMs)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setTimeoutAfter(countdownTimeoutMs(state.startEpochMs, nowMs))
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setCategory(Notification.CATEGORY_EVENT)
                    .setContentIntent(pi)
                applyPromotedOngoing(builder, "${state.minutesUntil}m")
                runCatching { nm.notify(ID_CLASS, builder.build()) }
            }

            ClassLiveState.Idle -> nm.cancel(ID_CLASS)
        }

        nextClassLiveTransitionEpochMs(timetable, now)?.let { nextAt ->
            scheduleRefreshAlarm(context, nextAt)
        }
    }

    /** 供各类后台广播接收器顺带刷新实况窗，防止国产系统延迟单一闹钟导致倒计时过期。 */
    fun refreshFromDisk(context: Context) {
        val appCtx = context.applicationContext
        val prefs = UiPrefs(appCtx)
        val timetable = TimetableStore(File(appCtx.filesDir, "timetable.json")).load()?.normalized() ?: return
        refreshClassCapsule(appCtx, timetable, prefs.liveCapsuleEnabled)
    }

    fun updateWasherCapsule(
        context: Context,
        title: String,
        modeName: String?,
        totalSec: Int,
        remainSec: Int,
        running: Boolean,
        enabled: Boolean = UiPrefs(context).liveCapsuleEnabled,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!enabled || !running || remainSec <= 0 || !canNotify(context)) {
            nm.cancel(ID_WASHER)
            return
        }
        ensureChannel(context)
        val nowMs = System.currentTimeMillis()
        val endMs = nowMs + remainSec * 1000L
        val pi = PendingIntent.getActivity(
            context,
            ID_WASHER,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_LIFE)
                putExtra(MainActivity.EXTRA_LIFE_SUBTAB, LIFE_TAB_UJING)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val subtitle = buildString {
            if (!modeName.isNullOrBlank()) append(modeName).append(" · ")
            append("剩余约 ").append((remainSec + 59) / 60).append(" 分钟")
        }
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("U净洗衣中 · $title")
            .setContentText(subtitle)
            .setWhen(endMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(countdownTimeoutMs(endMs, nowMs))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(pi)
        if (totalSec > 0) {
            val progress = (((totalSec - remainSec).coerceAtLeast(0) * 100L) / totalSec).toInt().coerceIn(0, 100)
            builder.setProgress(100, progress, false)
        }
        applyPromotedOngoing(builder, "${(remainSec + 59) / 60}m")
        runCatching { nm.notify(ID_WASHER, builder.build()) }
    }

    fun cancelWasherCapsule(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_WASHER)
    }

    private fun applyPromotedOngoing(builder: Notification.Builder, chipText: String) {
        if (Build.VERSION.SDK_INT < 36) return
        runCatching {
            builder.javaClass.getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                .invoke(builder, true)
        }
        runCatching {
            builder.javaClass.getMethod("setShortCriticalText", CharSequence::class.java)
                .invoke(builder, chipText)
        }
    }

    private fun scheduleRefreshAlarm(context: Context, atEpochMs: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_REFRESH_ALARM,
            Intent(context, LiveCapsuleReceiver::class.java).setAction(ACTION_REFRESH_CAPSULE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        val scheduled = if (exact) {
            runCatching {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atEpochMs, pi)
                true
            }.getOrDefault(false)
        } else {
            false
        }
        if (!scheduled) {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atEpochMs, pi) }
        }
    }

    private fun cancelRefreshAlarm(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_REFRESH_ALARM,
            Intent(context, LiveCapsuleReceiver::class.java).setAction(ACTION_REFRESH_CAPSULE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        am.cancel(pi)
    }
}

class LiveCapsuleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != LiveCapsuleNotifier.ACTION_REFRESH_CAPSULE) return
        LiveCapsuleNotifier.refreshFromDisk(context)
    }
}
