package com.zhou.kebiao.data

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 崩溃守护（I）。
 *
 * ## 为什么需要
 * 全项目原本**没有** `Thread.setDefaultUncaughtExceptionHandler`。
 * 用户遇到崩溃只看到"应用已停止"，开发者拿不到任何信息 ——
 * 无法知道是哪个机型、哪个操作触发的。
 *
 * ## 设计原则（遵守"数据只留本机"）
 * - 崩溃日志**只写本地文件**，不联网、不上报
 * - 保留最近 [MAX_LOGS] 份，避免磁盘变大
 * - 下次启动可读取最近一份，用提示条告知"上次异常退出"
 * - 设置页可导出给开发者（由用户自己决定是否发送）
 *
 * ## 实现注意
 * 必须在 `Application.onCreate` 里尽早安装，否则捕获不到启动期崩溃。
 * 安装时要**保留原 handler 并继续转发**，否则系统默认的崩溃对话框不会出现，
 * 用户会看到应用"静默消失"。
 */
object CrashGuard {

    private const val DIR = "crash"
    private const val MAX_LOGS = 5
    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    private var installed = false

    /**
     * 安装全局异常捕获。幂等，重复调用无副作用。
     *
     * @param onCrash 崩溃时的附加信息回调（可为空）。**不要**在这里做耗时操作。
     */
    fun install(context: Context, onCrash: ((File) -> Unit)? = null) {
        if (installed) return
        installed = true

        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val file = runCatching { writeCrashLog(appContext, thread, throwable) }.getOrNull()
            runCatching { onCrash?.invoke(file ?: File("")) }
            // 继续交给原 handler，保证系统正常的崩溃处理（不吞掉崩溃）
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun writeCrashLog(context: Context, thread: Thread, throwable: Throwable): File {
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))

        val text = buildString {
            appendLine("时间: ${LocalDateTime.now().format(STAMP)}")
            appendLine("线程: ${thread.name}")
            appendLine("版本: ${appVersion(context)}")
            appendLine("机型: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            appendLine("系统: Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            appendLine("--- 堆栈 ---")
            append(sw.toString())
        }

        val file = File(dir, "${LocalDateTime.now().format(STAMP)}.txt")
        file.writeText(text, Charsets.UTF_8)
        prune(dir)
        return file
    }

    private fun appVersion(context: Context): String = runCatching {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        "${pi.versionName} (${if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()})"
    }.getOrDefault("unknown")

    private fun prune(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.name }
            ?: return
        files.drop(MAX_LOGS).forEach { it.delete() }
    }

    /** 最近一份崩溃日志（下次启动时用于提示） */
    fun latest(context: Context): File? =
        File(context.filesDir, DIR)
            .listFiles { f -> f.isFile && f.name.endsWith(".txt") }
            ?.maxByOrNull { it.name }

    fun listAll(context: Context): List<File> =
        File(context.filesDir, DIR)
            .listFiles { f -> f.isFile && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.name }
            .orEmpty()

    fun clear(context: Context) {
        listAll(context).forEach { it.delete() }
    }
}