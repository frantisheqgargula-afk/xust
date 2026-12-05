package com.zhou.kebiao.life.parcel

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zhou.kebiao.MainActivity
import com.zhou.kebiao.R
import com.zhou.kebiao.life.LIFE_TAB_PARCEL
import com.zhou.kebiao.ui.TAB_LIFE
import com.zhou.kebiao.widget.WidgetRefresher
import java.io.File
import java.io.FileOutputStream

/**
 * 快递取件系统桥接层：
 * 1. 纯本机读取短信收件箱（近 N 天）解析取件码，绝不联网上传；
 * 2. 身份码一键直达（淘宝校园驿站 / 拼多多我的包裹 / 微信驿收发快递管家 / 支付宝菜鸟 / 顺丰），
 *    跳转同时在系统顶栏自动置顶全部未取件码，无需来回切软件；
 * 3. 可选本地广播接收新短信 + 系统通知栏监听（自动抓取拼多多/淘宝/微信/菜鸟/5G服务短信推送）。
 */
object ParcelSystemBridge {

    const val ACTION_DISMISS_PIN = "com.zhou.kebiao.action.DISMISS_PARCEL_PIN"
    const val ACTION_PARCEL_UPDATED = "com.zhou.kebiao.action.PARCEL_UPDATED"
    private const val PIN_CHANNEL_ID = "parcel_pickup_pin"
    private const val PIN_NOTIFY_ID = 40_001
    private const val CUSTOM_QR_FILENAME = "parcel_identity_qr.jpg"

    private const val TAOBAO_PKG = "com.taobao.taobao"
    private const val PDD_PKG = "com.xunmeng.pinduoduo"
    private const val WECHAT_PKG = "com.tencent.mm"
    private const val CAINIAO_PKG = "com.cainiao.wireless"
    private const val SF_PKGS_0 = "com.sf.activity"
    private const val SF_PKGS_1 = "com.sf.express"

    fun storeFile(context: Context): File = File(context.applicationContext.filesDir, "parcel_state.json")

    fun hasSmsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    fun isNotificationListenerEnabled(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context.applicationContext)
            .contains(context.packageName)

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** 纯本机读取最近 days 天短信并解析为 ParcelItem 列表。 */
    fun scanInboxSms(
        context: Context,
        days: Int,
        rules: ParcelRules,
    ): List<ParcelItem> {
        if (!hasSmsPermission(context)) return emptyList()
        val cutoffMs = System.currentTimeMillis() - days.coerceIn(1, 60) * 24L * 3600L * 1000L
        val out = mutableListOf<ParcelItem>()
        val uri = Uri.parse("content://sms/inbox")
        val projection = arrayOf("_id", "body", "date")

        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                "date >= ?",
                arrayOf(cutoffMs.toString()),
                "date DESC",
            )?.use { cursor ->
                val bodyCol = cursor.getColumnIndex("body")
                val dateCol = cursor.getColumnIndex("date")
                val idCol = cursor.getColumnIndex("_id")
                var scanned = 0
                while (cursor.moveToNext() && scanned < 600) {
                    scanned++
                    val body = if (bodyCol >= 0) cursor.getString(bodyCol).orEmpty() else continue
                    val dateMs = if (dateCol >= 0) cursor.getLong(dateCol) else System.currentTimeMillis()
                    val smsId = if (idCol >= 0) cursor.getString(idCol).orEmpty() else dateMs.toString()
                    val parsedList = ParcelParser.parseMessage(body, rules)
                    parsedList.forEachIndexed { idx, entry ->
                        out += ParcelItem(
                            id = "sms:${smsId}:$idx:${entry.code}",
                            station = entry.station,
                            code = entry.code,
                            carrier = entry.carrier,
                            lockerNumber = entry.lockerNumber,
                            compartmentNumber = entry.compartmentNumber,
                            rawBody = body,
                            receivedAtMs = dateMs,
                            source = "短信",
                        )
                    }
                }
            }
        }
        return out
    }

    // ---------------- 顶栏置顶取件码通知（配合身份码界面免来回切软件） ----------------

    private fun ensurePinChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(PIN_CHANNEL_ID) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    PIN_CHANNEL_ID,
                    "取件码顶栏置顶",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "跳转淘宝/拼多多/微信驿收发亮身份码时，在通知栏置顶显示待取件码"
                    enableVibration(false)
                    setSound(null, null)
                }
            )
        }
    }

    fun pinPendingCodesNotification(
        context: Context,
        pendingItems: List<ParcelItem>,
        targetLabel: String,
    ) {
        if (pendingItems.isEmpty()) return
        ensurePinChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val grouped = pendingItems.groupBy { it.station }
        val compactSummary = pendingItems.take(5).joinToString(" · ") { it.code } +
            if (pendingItems.size > 5) " 等${pendingItems.size}件" else ""

        val inbox = NotificationCompat.InboxStyle()
            .setBigContentTitle("待取快递 (${pendingItems.size} 件) · $targetLabel")
        grouped.entries.take(6).forEach { (station, items) ->
            val codesStr = items.joinToString("  /  ") { it.code }
            inbox.addLine("【$station】$codesStr")
        }
        inbox.setSummaryText("亮码同时核对取件码，取完点「收起」")

        val openAppIntent = PendingIntent.getActivity(
            context,
            401,
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_LIFE)
                putExtra(MainActivity.EXTRA_LIFE_SUBTAB, LIFE_TAB_PARCEL)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissIntent = PendingIntent.getBroadcast(
            context,
            402,
            Intent(context, ParcelPinActionReceiver::class.java).setAction(ACTION_DISMISS_PIN),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, PIN_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("待取 (${pendingItems.size}件) · $targetLabel")
            .setContentText(compactSummary)
            .setStyle(inbox)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "返回划掉已取", openAppIntent)
            .addAction(0, "取完收起", dismissIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(PIN_NOTIFY_ID, notification)
        }
    }

    fun dismissPinnedNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(PIN_NOTIFY_ID)
        }
    }

    // ---------------- 身份码一键直达（参考 MIT 项目 shareven/parcel） ----------------

    fun openTaobaoIdentity(context: Context, pendingItems: List<ParcelItem>) {
        pinPendingCodesNotification(context, pendingItems, "淘宝身份码")
        val schoolLastMile =
            "https://pages-fast.m.taobao.com/wow/z/uniapp/1100333/last-mile-fe/m-end-school-tab/home"
        val authCodeFallback =
            "https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html?bizEntry=ALIPAY_GUOGUO"
        val candidates = listOf(
            "tbopen://m.taobao.com/tbopen/index.html?h5Url=${Uri.encode(schoolLastMile)}",
            "tbopen://m.taobao.com/tbopen/index.html?h5Url=${Uri.encode(authCodeFallback)}",
        )
        for (url in candidates) {
            if (tryStartView(context, url)) return
        }
        val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(schoolLastMile)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setClassName(TAOBAO_PKG, "com.taobao.browser.BrowserActivity")
        }
        if (runCatching { context.startActivity(browserIntent); true }.getOrDefault(false)) return
        if (tryLaunchPackage(context, TAOBAO_PKG)) return
        if (tryStartView(context, "cainiao://")) return
        Toast.makeText(context, "未检测到「淘宝」或「菜鸟」App，请先安装", Toast.LENGTH_LONG).show()
    }

    fun openPddIdentity(context: Context, pendingItems: List<ParcelItem>) {
        pinPendingCodesNotification(context, pendingItems, "拼多多身份码")
        val schemes = listOf(
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package",
            "pinduoduo://com.xunmeng.pinduoduo/",
            "pinduoduo://",
        )
        for (s in schemes) {
            if (tryStartView(context, s)) return
        }
        if (tryLaunchPackage(context, PDD_PKG)) return
        Toast.makeText(context, "未检测到「拼多多」App，请先安装", Toast.LENGTH_LONG).show()
    }

    fun openWeChatYishoufa(context: Context, pendingItems: List<ParcelItem>) {
        pinPendingCodesNotification(context, pendingItems, "驿收发快递管家")
        if (tryLaunchPackage(context, WECHAT_PKG)) {
            val tip = if (pendingItems.isNotEmpty()) {
                "待取件码已置顶到通知栏，微信下拉点「驿收发快递管家」即可亮码"
            } else {
                "已打开微信，下拉点「驿收发快递管家」即可亮身份码"
            }
            Toast.makeText(context, tip, Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(context, "未检测到「微信」App", Toast.LENGTH_LONG).show()
    }

    fun openAlipayCainiao(context: Context, pendingItems: List<ParcelItem>) {
        pinPendingCodesNotification(context, pendingItems, "支付宝菜鸟")
        if (tryStartView(context, "alipays://platformapi/startapp?appId=20000754")) return
        if (tryStartView(context, "cainiao://")) return
        if (tryLaunchPackage(context, CAINIAO_PKG)) return
        Toast.makeText(context, "未检测到「支付宝」或「菜鸟」App", Toast.LENGTH_LONG).show()
    }

    fun openSfExpress(context: Context, pendingItems: List<ParcelItem>) {
        pinPendingCodesNotification(context, pendingItems, "顺丰速运")
        if (tryLaunchPackage(context, SF_PKGS_0) || tryLaunchPackage(context, SF_PKGS_1)) return
        openWeChatYishoufa(context, pendingItems)
    }

    private fun tryStartView(context: Context, url: String): Boolean =
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)

    private fun tryLaunchPackage(context: Context, pkg: String): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    // ---------------- 自定义固定身份码图片本地保存（如校园固定码驿站/截屏码） ----------------

    fun customQrFile(context: Context): File =
        File(context.applicationContext.filesDir, CUSTOM_QR_FILENAME)

    fun saveCustomQrImage(context: Context, uri: Uri): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (maxDim / sample > 1200) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return false
        FileOutputStream(customQrFile(context)).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        bmp.recycle()
        true
    }.getOrDefault(false)

    fun loadCustomQrBitmap(context: Context): Bitmap? {
        val f = customQrFile(context)
        if (!f.exists()) return null
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    fun clearCustomQrImage(context: Context) {
        customQrFile(context).delete()
    }

    /** 供后台短信广播 / 通知监听写入本地并刷新桌面小组件。 */
    internal fun ingestIncomingMessage(
        context: Context,
        body: String,
        receivedAtMs: Long,
        source: String,
    ): Int {
        val store = ParcelStore(storeFile(context))
        val cur = store.load()
        val parsed = ParcelParser.parseMessage(body, cur.rules)
        if (parsed.isEmpty()) return 0

        val incoming = parsed.mapIndexed { idx, entry ->
            ParcelItem(
                id = "$source:$receivedAtMs:$idx:${entry.code}",
                station = entry.station,
                code = entry.code,
                carrier = entry.carrier,
                lockerNumber = entry.lockerNumber,
                compartmentNumber = entry.compartmentNumber,
                rawBody = body,
                receivedAtMs = receivedAtMs,
                source = source,
            )
        }
        val merged = ParcelParser.mergeParcels(cur.items, incoming)
        val addedCount = (merged.size - cur.items.size).coerceAtLeast(0)
        store.save(cur.copy(items = merged))
        WidgetRefresher.refreshAll(context.applicationContext)
        runCatching {
            context.sendBroadcast(
                Intent(ACTION_PARCEL_UPDATED).setPackage(context.packageName)
            )
        }
        return addedCount
    }
}

/** 处理顶栏置顶取件码通知上的「取完收起」按钮。 */
class ParcelPinActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ParcelSystemBridge.ACTION_DISMISS_PIN) {
            ParcelSystemBridge.dismissPinnedNotification(context)
        }
    }
}

/** 收到新短信时在本地静默提取快递取件码（需用户已授短信权限且未关闭自动识别）。 */
class ParcelSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!ParcelSystemBridge.hasSmsPermission(context)) return
        val store = ParcelStore(ParcelSystemBridge.storeFile(context))
        if (!store.load().smsAutoCapture) return

        val msgs = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull() ?: return
        val combined = msgs.joinToString("") { it.messageBody.orEmpty() }
        val ts = msgs.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
        if (combined.isNotBlank()) {
            ParcelSystemBridge.ingestIncomingMessage(context.applicationContext, combined, ts, "短信")
        }
    }
}

/**
 * 可选系统通知监听：自动捕获拼多多、淘宝、菜鸟、微信（驿收发快递管家/菜鸟服务/朋友代取）、
 * 抖音、小红书、京东及 5G 网络短信通知中的取件码，纯本机过滤与保存。
 */
class ParcelNotificationListener : NotificationListenerService() {

    private val watchedPackages = setOf(
        "com.xunmeng.pinduoduo",
        "com.taobao.taobao",
        "com.cainiao.wireless",
        "com.tencent.mm",
        "com.ss.android.ugc.aweme",
        "com.xingin.xhs",
        "com.jingdong.app.mall",
        "com.sf.activity",
        "com.sf.express",
        "com.android.mms",
        "com.google.android.apps.messaging",
        "com.xiaomi.mms",
        "com.coloros.mms",
        "com.huawei.mms",
        "com.samsung.android.messaging",
    )

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (ParcelSystemBridge.isNotificationListenerEnabled(applicationContext)) {
            runCatching {
                requestRebind(ComponentName(this, ParcelNotificationListener::class.java))
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val status = sbn ?: return
        if (status.isOngoing) return
        val pkg = status.packageName ?: return
        if (pkg == applicationContext.packageName) return
        if (pkg !in watchedPackages) return

        val extras = status.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val text = (bigText.ifBlank { normalText }).trim()
        if (text.isBlank()) return

        val full = if (title.isNotBlank() && !text.contains(title)) "【$title】$text" else text
        val source = when (pkg) {
            "com.tencent.mm" -> "微信通知"
            "com.xunmeng.pinduoduo" -> "拼多多通知"
            "com.taobao.taobao", "com.cainiao.wireless" -> "淘宝/菜鸟通知"
            else -> "通知"
        }
        ParcelSystemBridge.ingestIncomingMessage(
            context = applicationContext,
            body = full,
            receivedAtMs = status.postTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
            source = source,
        )
    }
}
