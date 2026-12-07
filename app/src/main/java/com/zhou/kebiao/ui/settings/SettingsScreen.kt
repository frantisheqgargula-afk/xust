package com.zhou.kebiao.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.zhou.kebiao.data.AppBackupManager
import com.zhou.kebiao.notify.AutoMuteManager
import com.zhou.kebiao.notify.LiveCapsuleNotifier
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.UiPrefs
import com.zhou.kebiao.ui.components.LiquidSegmentedBar
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.theme.AppThemeStyle
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.Coral
import com.zhou.kebiao.ui.theme.DarkModeOption
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.ElevationCard
import com.zhou.kebiao.ui.theme.ErrorRed
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RadiusPanel
import com.zhou.kebiao.ui.theme.RowLine
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.ShadowSoft
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextPageTitle
import com.zhou.kebiao.ui.theme.TextTitle
import com.zhou.kebiao.update.AppReleaseInfo
import com.zhou.kebiao.update.AppUpdater
import com.zhou.kebiao.update.UpdateCheckResult
import com.zhou.kebiao.widget.WidgetRefresher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    state: AppState,
    onRequestSyncAll: () -> Unit = {},
    onUpdateAvailable: (AppReleaseInfo) -> Unit = {},
) {
    val timetable = state.timetable
    var editing by remember { mutableStateOf<SettingField?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val context = LocalContext.current
    val currentVersionName = remember { AppUpdater.installedVersionName(context) }
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val owner = context as? LifecycleOwner
        if (owner == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) resumeTick++
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
    }
    val canPostPromoted = remember(resumeTick) { LiveCapsuleNotifier.canPostPromoted(context) }
    val notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        state.setClassReminder(granted)
    }

    val wallpaperPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = state.saveWallpaper(uri)
                Toast.makeText(
                    context,
                    if (ok) "课表背景图已设置" else "读取图片失败，请换一张试试",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val backupExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) { AppBackupManager.exportToUri(context, uri) }
                res.onSuccess {
                    Toast.makeText(context, "已导出全量备份（${it.files.size} 项数据）", Toast.LENGTH_LONG).show()
                }.onFailure {
                    Toast.makeText(context, "导出失败：${it.message ?: "请重试"}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val backupImporter = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) { AppBackupManager.importFromUri(context, uri) }
                res.onSuccess { summary ->
                    state.reloadAllAfterRestore()
                    Toast.makeText(
                        context,
                        "已恢复 ${summary.restoredFiles} 项数据与 ${summary.restoredPrefs} 项设置",
                        Toast.LENGTH_LONG,
                    ).show()
                }.onFailure {
                    Toast.makeText(context, "恢复失败：${it.message ?: "文件格式无效"}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val hasDndPermission = AutoMuteManager.hasDndPermission(context)

    Column(
        Modifier
            .fillMaxSize()
            .background(Canvas)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = "设置",
            style = TextPageTitle,
            color = InkPrimary,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp),
        )

        SettingGroup("外观与主题") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text("配色主题", style = TextItem, color = InkPrimary)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemeSwatchCard(
                        style = AppThemeStyle.ICE_BLUE,
                        dotA = Color(0xFF2563EB),
                        dotB = Color(0xFFE0F2FE),
                        selected = state.themeStyle == AppThemeStyle.ICE_BLUE,
                        onClick = { state.updateThemeStyle(AppThemeStyle.ICE_BLUE) },
                        modifier = Modifier.weight(1f),
                    )
                    ThemeSwatchCard(
                        style = AppThemeStyle.DYNAMIC,
                        dotA = Color(0xFF7C3AED),
                        dotB = Color(0xFF0D9488),
                        selected = state.themeStyle == AppThemeStyle.DYNAMIC,
                        onClick = { state.updateThemeStyle(AppThemeStyle.DYNAMIC) },
                        modifier = Modifier.weight(1f),
                    )
                    ThemeSwatchCard(
                        style = AppThemeStyle.WARM_CREAM,
                        dotA = Color(0xFFB85A45),
                        dotB = Color(0xFFFBF4E7),
                        selected = state.themeStyle == AppThemeStyle.WARM_CREAM,
                        onClick = { state.updateThemeStyle(AppThemeStyle.WARM_CREAM) },
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(14.dp))
                Text("深浅模式", style = TextItem, color = InkPrimary)
                Spacer(Modifier.height(8.dp))
                val darkOptions = DarkModeOption.entries
                LiquidSegmentedBar(
                    items = darkOptions.map { it.label },
                    selectedIndex = darkOptions.indexOf(state.darkModeOption).coerceAtLeast(0),
                    onSelect = { idx -> state.updateDarkMode(darkOptions[idx]) },
                    compact = true,
                )
            }

            HorizontalDivider(
                color = RowLine,
                thickness = 1.dp,
                modifier = Modifier.padding(start = 14.dp),
            )

            SettingRow(
                label = "课表自定义背景图",
                value = if (state.hasWallpaper) "已设置（点击更换）" else "点击从相册选择",
                editable = true,
                last = !state.hasWallpaper,
            ) {
                wallpaperPicker.launch(arrayOf("image/*"))
            }

            if (state.hasWallpaper) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("课程卡片不透明度", style = TextItem, color = InkPrimary)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${state.cardOpacityPercent}%",
                            style = TextBodySmall,
                            color = SemanticBlue,
                        )
                    }
                    Slider(
                        value = state.cardOpacityPercent.toFloat(),
                        onValueChange = { state.updateCardOpacityPercent(it.roundToInt()) },
                        valueRange = UiPrefs.MIN_CARD_OPACITY_PERCENT.toFloat()..
                            UiPrefs.MAX_CARD_OPACITY_PERCENT.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = SemanticBlue,
                            activeTrackColor = SemanticBlue,
                            inactiveTrackColor = DividerLine,
                        ),
                    )
                    Text(
                        text = "清除课表背景图",
                        style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                        color = ErrorRed,
                        modifier = Modifier
                            .clickable {
                                state.clearWallpaper()
                                Toast.makeText(context, "已清除课表背景图", Toast.LENGTH_SHORT).show()
                            }
                            .padding(vertical = 4.dp),
                    )
                }
            }
        }

        SettingGroup("教务同步与校外网络") {
            SettingRow("一键同步西科大教务", "课表 / 成绩 / 考试", editable = true) {
                onRequestSyncAll()
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("校外 WebVPN 模式", style = TextItem, color = InkPrimary)
                        Text(
                            "校外无法直连教务系统时开启，经学校 WebVPN 登录",
                            style = TextCaption,
                            color = InkTertiary,
                        )
                    }
                    Switch(
                        checked = state.webVpnEnabled,
                        onCheckedChange = { state.updateWebVpnEnabled(it) },
                    )
                }
            }
            HorizontalDivider(
                color = RowLine,
                thickness = 1.dp,
                modifier = Modifier.padding(start = 14.dp),
            )
            SettingRow(
                label = "WebVPN 入口地址",
                value = state.webVpnUrl.removePrefix("https://").removePrefix("http://").trimEnd('/'),
                editable = true,
                last = true,
            ) {
                editing = SettingField.WEBVPN_URL
            }
        }

        SettingGroup("课表显示") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("隐藏非本周课程", style = TextItem, color = InkPrimary)
                        Text(
                            "课表只显示当前周要上的课，隐藏灰色非本周格子",
                            style = TextCaption,
                            color = InkTertiary,
                        )
                    }
                    Switch(
                        checked = state.hideInactiveCourses,
                        onCheckedChange = { state.updateHideInactiveCourses(it) },
                    )
                }
            }
            HorizontalDivider(
                color = RowLine,
                thickness = 1.dp,
                modifier = Modifier.padding(start = 14.dp),
            )
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("课表行高", style = TextItem, color = InkPrimary)
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${state.gridRowHeightDp} dp",
                        style = TextBodySmall,
                        color = SemanticBlue,
                    )
                }
                Slider(
                    value = state.gridRowHeightDp.toFloat(),
                    onValueChange = { state.setGridRowHeight(it.roundToInt()) },
                    valueRange = UiPrefs.MIN_GRID_ROW_HEIGHT_DP.toFloat()..
                        UiPrefs.MAX_GRID_ROW_HEIGHT_DP.toFloat(),
                    steps = (UiPrefs.MAX_GRID_ROW_HEIGHT_DP - UiPrefs.MIN_GRID_ROW_HEIGHT_DP) /
                        UiPrefs.GRID_ROW_HEIGHT_STEP_DP - 1,
                    colors = SliderDefaults.colors(
                        thumbColor = SemanticBlue,
                        activeTrackColor = SemanticBlue,
                        inactiveTrackColor = DividerLine,
                    ),
                )
                Text(
                    text = "调小后一屏能多看几节；调大卡片更宽松",
                    style = TextCaption,
                    color = InkTertiary,
                )
            }
        }

        SettingGroup("学期") {
            SettingRow("学期名称", timetable.semesterName, editable = true) {
                editing = SettingField.SEMESTER_NAME
            }
            SettingRow("开学第一周周一", timetable.firstMonday, editable = true) {
                editing = SettingField.FIRST_MONDAY
            }
            SettingRow("学期总周数", "${timetable.totalWeeks} 周", editable = true, last = true) {
                editing = SettingField.TOTAL_WEEKS
            }
        }

        SettingGroup("桌面小组件") {
            SettingRow("立即刷新小组件", "课表 / 倒计时 / 学习通 / 取件码", editable = true) {
                WidgetRefresher.refreshAll(context.applicationContext)
                Toast.makeText(context, "已刷新全部桌面小组件", Toast.LENGTH_SHORT).show()
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = "长按桌面空白处 → 添加小组件 → 找到「西科助手」，支持「西科今日课表」「下节课与考试倒计时」「西科学习通作业」「西科取件码」（自动适配系统深浅色）。",
                    style = TextCaption,
                    color = InkTertiary,
                )
            }
        }

        SettingGroup("提醒与实况") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("上课前 12 分钟提醒", style = TextItem, color = InkPrimary)
                        Text(
                            "用系统通知提醒课程、时间与地点",
                            style = TextCaption,
                            color = InkTertiary,
                        )
                    }
                    Switch(
                        checked = state.classReminderEnabled,
                        onCheckedChange = { next ->
                            when {
                                !next -> state.setClassReminder(false)

                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED ->
                                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)

                                else -> state.setClassReminder(true)
                            }
                        },
                    )
                }
                if (state.classReminderEnabled && !notificationsAllowed) {
                    Text(
                        text = "系统通知被关掉了，提醒不会出现。点这里去打开",
                        style = TextCaption,
                        color = ErrorRed,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .clickable {
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                )
                            },
                    )
                }
            }

            HorizontalDivider(
                color = RowLine,
                thickness = 1.dp,
                modifier = Modifier.padding(start = 14.dp),
            )

            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("锁屏 / 原子岛实时实况窗", style = TextItem, color = InkPrimary)
                        Text(
                            "上课中、课前 90 分钟与 U净洗衣倒计时；Android 16/17 自动启用原生实况胶囊与进度条",
                            style = TextCaption,
                            color = InkTertiary,
                        )
                    }
                    Switch(
                        checked = state.liveCapsuleEnabled,
                        onCheckedChange = { next ->
                            if (next && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.POST_NOTIFICATIONS
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            state.setLiveCapsule(next)
                        },
                    )
                }
                if (state.liveCapsuleEnabled && Build.VERSION.SDK_INT >= 36) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1.25f)
                                .bouncyClick(pressedScale = 0.96f) {
                                    LiveCapsuleNotifier.openPromotedSettings(context)
                                }
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (canPostPromoted) Color(0xFFD1FAE5) else NextCourseFill)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (canPostPromoted) "✓ 实况/原子岛已授权" else "开启系统实况/原子岛 ›",
                                style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                                color = if (canPostPromoted) Color(0xFF059669) else SemanticBlue,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(0.85f)
                                .bouncyClick(pressedScale = 0.96f) {
                                    val r = LiveCapsuleNotifier.sendTestPromotedCapsule(context)
                                    val msg = when {
                                        !r.posted -> "发送失败，请先允许应用通知权限"
                                        !r.canPostPromoted -> "已发测试实况（规范符合=${r.hasPromotableCharacteristics}），但系统尚未授权实况/原子岛，请点左侧去开启"
                                        else -> "已发 3 分钟测试实况到顶栏/原子岛（规范符合=${r.hasPromotableCharacteristics}）"
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                }
                                .clip(RoundedCornerShape(10.dp))
                                .background(SurfaceMuted)
                                .border(1.dp, DividerLine, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "测试上岛",
                                style = TextCaption.copy(fontWeight = FontWeight.Medium),
                                color = InkPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                color = RowLine,
                thickness = 1.dp,
                modifier = Modifier.padding(start = 14.dp),
            )

            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("上课自动静音 / 震动联动", style = TextItem, color = InkPrimary)
                        Text(
                            "上课前 2 分钟自动切换，连堂课无缝保持，下课自动恢复原铃声",
                            style = TextCaption,
                            color = InkTertiary,
                        )
                    }
                    Switch(
                        checked = state.autoMuteEnabled,
                        onCheckedChange = { next ->
                            state.setAutoMute(next)
                            if (next && state.autoMuteSilent && !hasDndPermission) {
                                Toast.makeText(context, "切彻底静音需授权勿扰权限，未授权将自动先用震动模式", Toast.LENGTH_LONG).show()
                            }
                        },
                    )
                }
                if (state.autoMuteEnabled) {
                    Spacer(Modifier.height(8.dp))
                    LiquidSegmentedBar(
                        items = listOf("上课时震动", "彻底静音"),
                        selectedIndex = if (state.autoMuteSilent) 1 else 0,
                        onSelect = { idx ->
                            val wantSilent = idx == 1
                            state.setAutoMuteSilentMode(wantSilent)
                            if (wantSilent && !hasDndPermission) {
                                AutoMuteManager.openDndSettings(context)
                            }
                        },
                        compact = true,
                    )
                    if (state.autoMuteSilent && !hasDndPermission) {
                        Text(
                            text = "切换「彻底静音」需要系统勿扰权限，点此去授权（未授权时自动用震动替代）",
                            style = TextCaption,
                            color = SemanticBlue,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .clickable { AutoMuteManager.openDndSettings(context) },
                        )
                    }
                }
            }
        }

        SettingGroup("备份与数据迁移") {
            SettingRow("导出全部本地备份", "含课表/成绩/学习通/U净/趣智/取件码", editable = true) {
                val stamp = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                backupExporter.launch("xust-helper-backup-$stamp.json")
            }
            SettingRow("从备份文件恢复", "从旧版升级或换机一键迁移数据", editable = true, last = true) {
                backupImporter.launch(arrayOf("application/json", "*/*"))
            }
        }

        SettingGroup("关于") {
            SettingRow(
                label = "检查软件更新",
                value = if (checkingUpdate) "正在检查…" else "当前 v$currentVersionName",
                editable = !checkingUpdate,
            ) {
                if (checkingUpdate) return@SettingRow
                scope.launch {
                    checkingUpdate = true
                    val res = AppUpdater.checkLatestRelease(context)
                    checkingUpdate = false
                    when (res) {
                        is UpdateCheckResult.UpdateAvailable -> onUpdateAvailable(res.info)
                        is UpdateCheckResult.UpToDate -> {
                            val msg = if (res.note.isNotBlank()) {
                                "${res.note}（当前 v${res.currentVersionName}）"
                            } else {
                                "当前已是最新版本 (v${res.currentVersionName})"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                        is UpdateCheckResult.Error -> {
                            Toast.makeText(context, "检查失败：${res.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            SettingRow(
                label = "GitHub 发布页",
                value = "${AppUpdater.GITHUB_OWNER}/${AppUpdater.GITHUB_REPO}",
                editable = true,
            ) {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdater.RELEASES_PAGE_URL))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
            SettingRow("适配院校", "西安科技大学（正方新教务）", editable = false) {}
            SettingRow("隐私说明", "不存教务密码，数据仅存本机", editable = false) {}
            SettingRow("编辑作息时间", "去「课表」页点左侧时间栏", editable = false) {}
            SettingRow("开源致谢 (MIT)", "timetable · linyu · ujing · xxt · parcel", editable = false, last = true) {}
        }

        Spacer(Modifier.height(LocalBottomBarClearance.current + 16.dp))
    }

    when (editing) {
        null -> Unit

        SettingField.SEMESTER_NAME -> InputDialog(
            title = "学期名称",
            initial = timetable.semesterName,
            hint = "例如 2026-2027 第1学期",
            validate = { if (it.isBlank()) "学期名称不能为空" else null },
            onDismiss = { editing = null },
            onSave = { state.setSemesterName(it.trim()); editing = null },
        )

        SettingField.FIRST_MONDAY -> InputDialog(
            title = "开学第一周周一",
            initial = timetable.firstMonday,
            hint = "写成 yyyy-MM-dd，例如 2026-08-31",
            validate = { raw ->
                if (runCatching { LocalDate.parse(raw.trim()) }.isSuccess) null
                else "要写成 yyyy-MM-dd，例如 2026-08-31"
            },
            onDismiss = { editing = null },
            onSave = { state.setFirstMonday(it.trim()); editing = null },
        )

        SettingField.TOTAL_WEEKS -> InputDialog(
            title = "学期总周数",
            initial = timetable.totalWeeks.toString(),
            hint = "课表页只能翻到第 1 到第 N 周",
            validate = { raw ->
                val weeks = raw.trim().toIntOrNull()
                when {
                    weeks == null -> "总周数要填数字"
                    weeks < 1 || weeks > 30 -> "总周数要在 1 到 30 之间"
                    else -> null
                }
            },
            onDismiss = { editing = null },
            onSave = { raw ->
                raw.trim().toIntOrNull()?.let(state::setTotalWeeks)
                editing = null
            },
        )

        SettingField.WEBVPN_URL -> InputDialog(
            title = "WebVPN 入口地址",
            initial = state.webVpnUrl,
            hint = "以 http:// 或 https:// 开头，默认 ${UiPrefs.DEFAULT_WEBVPN_URL}",
            validate = { raw ->
                val t = raw.trim()
                when {
                    t.isBlank() -> null
                    t.startsWith("http://") || t.startsWith("https://") -> null
                    else -> "地址需以 http:// 或 https:// 开头"
                }
            },
            onDismiss = { editing = null },
            onSave = { raw ->
                state.updateWebVpnUrl(raw.trim())
                editing = null
            },
        )
    }
}

@Composable
private fun ThemeSwatchCard(
    style: AppThemeStyle,
    dotA: Color,
    dotB: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(if (selected) NextCourseFill else SurfaceMuted, tween(180), label = "swatch_bg")
    val border by animateColorAsState(if (selected) SemanticBlue else DividerLine, tween(180), label = "swatch_bd")
    Column(
        modifier = modifier
            .bouncyClick(pressedScale = 0.94f, onClick = onClick)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = border,
                shape = RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(dotA))
            Box(
                Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(dotB)
                    .border(0.5.dp, DividerLine, CircleShape)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = style.label,
            style = TextCaption.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) SemanticBlue else InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private enum class SettingField { SEMESTER_NAME, FIRST_MONDAY, TOTAL_WEEKS, WEBVPN_URL }

@Composable
private fun SettingGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Row(
            modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 3.5.dp, height = 12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Coral)
            )
            Spacer(Modifier.width(7.dp))
            Text(title, style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold), color = InkSecondary)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    ElevationCard,
                    RoundedCornerShape(RadiusCard),
                    ambientColor = ShadowSoft,
                    spotColor = ShadowSoft,
                )
                .clip(RoundedCornerShape(RadiusCard))
                .background(Surface),
            content = content,
        )
    }
}

@Composable
private fun SettingRow(
    label: String,
    value: String,
    editable: Boolean,
    last: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .bouncyClick(enabled = editable, pressedScale = 0.985f, haptic = false, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = TextItem, color = InkPrimary)
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            style = TextBodySmall,
            color = if (editable) SemanticBlue else InkTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (editable) {
            Text("  ›", style = TextItem, color = InkTertiary)
        }
    }
    if (!last) {
        HorizontalDivider(
            color = RowLine,
            thickness = 1.dp,
            modifier = Modifier.padding(start = 14.dp),
        )
    }
}

@Composable
private fun InputDialog(
    title: String,
    initial: String,
    hint: String,
    validate: (String) -> String?,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember(initial) { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        shape = RoundedCornerShape(RadiusPanel),
        onDismissRequest = onDismiss,
        title = { Text(title, style = TextTitle) },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    textStyle = TextBodySmall,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SemanticBlue,
                        unfocusedBorderColor = DividerLine,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(hint, style = TextCaption, color = InkTertiary, modifier = Modifier.padding(top = 6.dp))
                if (error != null) {
                    Text(error!!, style = TextCaption, color = ErrorRed)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val problem = validate(value)
                if (problem == null) onSave(value) else error = problem
            }) {
                Text("保存", style = TextItem, color = SemanticBlue)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", style = TextBodySmall, color = InkTertiary) }
        },
    )
}
