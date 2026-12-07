package com.zhou.kebiao.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 闹钟到点后弹通知：支持上课前提醒与学习通作业 DDL 提醒。 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ClassReminder.ACTION_REMIND -> {
                val title = intent.getStringExtra(ClassReminder.EXTRA_TITLE) ?: return
                val detail = intent.getStringExtra(ClassReminder.EXTRA_DETAIL).orEmpty()
                val id = intent.getIntExtra(ClassReminder.EXTRA_ID, 0)
                ClassReminder.showNotification(context, id, title, detail)
                LiveCapsuleNotifier.refreshFromDisk(context)
            }
            HomeworkReminder.ACTION_REMIND_DDL -> {
                val title = intent.getStringExtra(HomeworkReminder.EXTRA_TITLE) ?: return
                val detail = intent.getStringExtra(HomeworkReminder.EXTRA_DETAIL).orEmpty()
                val id = intent.getIntExtra(HomeworkReminder.EXTRA_ID, 30_000)
                HomeworkReminder.showNotification(context, id, title, detail)
            }
        }
    }
}
