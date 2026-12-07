package com.zhou.kebiao.notify

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import com.zhou.kebiao.data.MuteAction
import com.zhou.kebiao.data.Timetable
import com.zhou.kebiao.data.isCurrentlyInClass
import com.zhou.kebiao.data.upcomingAutoMuteEvents
import com.zhou.kebiao.ui.UiPrefs
import java.time.ZonedDateTime

/**
 * 上课自动静音 / 震动联动：
 * 依托课表时间自动排期 AlarmManager；仅当本应用切换了响铃模式时才记录并在下课后恢复原模式，
 * 避免干扰用户手动调节。
 */
object AutoMuteManager {

    const val ACTION_AUTO_MUTE = "com.zhou.kebiao.action.AUTO_MUTE"
    private const val EXTRA_ACTION = "mute_action"
    private const val EXTRA_SILENT = "silent_mode"
    private const val PREFS_NAME = "auto_mute_state"
    private const val KEY_IDS = "scheduled_ids"
    private const val KEY_APPLIED = "applied_by_app"
    private const val KEY_PREV_MODE = "prev_ringer_mode"
    private const val FIRST_ID = 40_000
    private const val MAX_ALARMS = 200

    fun hasDndPermission(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java)
        return nm.isNotificationPolicyAccessGranted
    }

    fun openDndSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun reschedule(
        context: Context,
        timetable: Timetable,
        enabled: Boolean,
        silentMode: Boolean,
    ) {
        cancelAll(context)
        if (!enabled) {
            restoreIfApplied(context)
            return
        }

        val now = ZonedDateTime.now()
        if (isCurrentlyInClass(timetable, now)) {
            applyMute(context, silentMode)
        } else {
            restoreIfApplied(context)
        }

        val events = upcomingAutoMuteEvents(timetable, now).take(MAX_ALARMS)
        if (events.isEmpty()) return

        val am = context.getSystemService(AlarmManager::class.java)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        val ids = mutableListOf<Int>()
        events.forEachIndexed { idx, event ->
            val id = FIRST_ID + idx
            val pi = buildPendingIntent(context, id, event.action, silentMode)
            val at = event.triggerAt.toInstant().toEpochMilli()
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
            ids += id
        }
        prefs(context).edit().putString(KEY_IDS, ids.joinToString(",")).apply()
    }

    fun cancelAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val p = prefs(context)
        val ids = p.getString(KEY_IDS, null)?.split(',')?.mapNotNull { it.toIntOrNull() }.orEmpty()
        ids.forEach { id ->
            val pi = PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, AutoMuteReceiver::class.java).setAction(ACTION_AUTO_MUTE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            am.cancel(pi)
        }
        p.edit().remove(KEY_IDS).apply()
    }

    internal fun applyMute(context: Context, silentMode: Boolean) {
        val targetMode = if (silentMode) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_VIBRATE
        if (silentMode && !hasDndPermission(context)) {
            // 无勿扰权限时自动退化为震动模式，绝不崩溃
            setRingerSafe(context, AudioManager.RINGER_MODE_VIBRATE, savePrev = true)
            return
        }
        setRingerSafe(context, targetMode, savePrev = true)
    }

    internal fun restoreIfApplied(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean(KEY_APPLIED, false)) return
        val prev = p.getInt(KEY_PREV_MODE, AudioManager.RINGER_MODE_NORMAL)
        p.edit().putBoolean(KEY_APPLIED, false).apply()
        val audio = context.getSystemService(AudioManager::class.java)
        runCatching {
            if (prev == AudioManager.RINGER_MODE_SILENT && !hasDndPermission(context)) {
                audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
            } else {
                audio.ringerMode = prev
            }
        }
    }

    private fun setRingerSafe(context: Context, mode: Int, savePrev: Boolean) {
        val audio = context.getSystemService(AudioManager::class.java)
        val p = prefs(context)
        if (savePrev && !p.getBoolean(KEY_APPLIED, false)) {
            p.edit()
                .putInt(KEY_PREV_MODE, audio.ringerMode)
                .putBoolean(KEY_APPLIED, true)
                .apply()
        }
        runCatching { audio.ringerMode = mode }
    }

    private fun buildPendingIntent(
        context: Context,
        id: Int,
        action: MuteAction,
        silentMode: Boolean,
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        id,
        Intent(context, AutoMuteReceiver::class.java).apply {
            this.action = ACTION_AUTO_MUTE
            putExtra(EXTRA_ACTION, action.name)
            putExtra(EXTRA_SILENT, silentMode)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun handleBroadcast(context: Context, intent: Intent) {
        if (intent.action != ACTION_AUTO_MUTE) return
        val uiPrefs = UiPrefs(context)
        if (!uiPrefs.autoMuteEnabled) return
        val actionName = intent.getStringExtra(EXTRA_ACTION) ?: return
        val silent = intent.getBooleanExtra(EXTRA_SILENT, uiPrefs.autoMuteSilent)
        when (runCatching { MuteAction.valueOf(actionName) }.getOrNull()) {
            MuteAction.ENTER_CLASS -> applyMute(context, silent)
            MuteAction.LEAVE_CLASS -> restoreIfApplied(context)
            null -> Unit
        }
    }
}

class AutoMuteReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AutoMuteManager.handleBroadcast(context, intent)
        LiveCapsuleNotifier.refreshFromDisk(context)
    }
}
