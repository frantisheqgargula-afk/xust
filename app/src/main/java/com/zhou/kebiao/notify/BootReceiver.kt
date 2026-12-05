package com.zhou.kebiao.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.zhou.kebiao.chaoxing.ChaoxingStore
import com.zhou.kebiao.data.TimetableStore
import com.zhou.kebiao.data.normalized
import com.zhou.kebiao.ui.UiPrefs
import com.zhou.kebiao.widget.WidgetRefresher
import java.io.File

/**
 * 重启后恢复上课提醒与学习通作业 DDL 闹钟，并刷新桌面小组件与跨日刷新计划。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = UiPrefs(context)
        WidgetRefresher.refreshAll(context)
        val cxState = ChaoxingStore(File(context.filesDir, "chaoxing_state.json")).load()
        if (cxState.isLoggedIn && cxState.ddlReminderEnabled) {
            HomeworkReminder.reschedule(context, cxState)
        }
        val store = TimetableStore(File(context.filesDir, "timetable.json"))
        val timetable = store.load()?.normalized() ?: return
        if (prefs.classReminderEnabled) {
            ClassReminder.reschedule(context, timetable)
        }
        AutoMuteManager.reschedule(context, timetable, prefs.autoMuteEnabled, prefs.autoMuteSilent)
        LiveCapsuleNotifier.refreshClassCapsule(context, timetable, prefs.liveCapsuleEnabled)
    }
}
