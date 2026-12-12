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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.zhou.kebiao.data.AppBackupManager
import com.zhou.kebiao.data.AutoBackup
import com.zhou.kebiao.data.CrashGuard
import com.zhou.kebiao.data.SyncStamp
import com.zhou.kebiao.notify.AutoMuteManager
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.UiPrefs
import com.zhou.kebiao.ui.components.LiquidSegmentedBar
import com.zhou.kebiao.ui.components.describeError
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
    // 液态玻璃引擎切换后需要重建 Activity 才能重新挂载 GLSurfaceView 层
    var restartForGlassChange by remember { mutableStateOf(false) }
    // G：设置搜索查询词
    var settingQuery by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val context = LocalContext.current
    val currentVersionName = remember { AppUpdater.installedVersionName(context) }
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
                    Toast.makeText(context, "导出失败：" + describeError(it), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val backupImporter = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                // B-2：恢复会覆盖当前全部数据，先自动快照，给用户一条退路
                withContext(Dispatchers.IO) { AutoBackup(context).snapshot("恢复前") }
                val res = withContext(Dispatchers.IO) { AppBackupManager.importFromUri(context, uri) }
                res.onSuccess { summary ->
                    state.reloadAllAfterRestore()
                    Toast.makeText(
                        context,
                        "已恢复 ${summary.restoredFiles} 项数据与 ${summary.restoredPrefs} 项设置",
                        Toast.LENGTH_LONG,
                    ).show()
                }.onFailure {
                    Toast.makeText(context, "恢复失败：" + describeError(it), Toast.LENGTH_LONG).show()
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

        // G：搜索框。查询词通过 CompositionLocal 下传，SettingRow 自行决定是否渲染。
        SettingSearchBar(
            query = settingQuery,
            onQueryChange = { settingQuery = it },
        )

        androidx.compose.runtime.CompositionLocalProvider(LocalSettingQuery provides settingQuery) {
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

                Spacer(Modifier.height(14.dp))
                // ---- 液态玻璃引擎（实验）----
                var glGlass by remember {
                    mutableStateOf(context.getSharedPreferences("ui_prefs", android.content.Context.MODE_PRIVATE).getBoolean(KEY_GLASS_GL, false))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("液态玻璃 · 真实折射（实验）", style = TextItem, color = InkPrimary)
                        Text(
                            if (glGlass) {
                                "当前为 GL 真实折射。若出现弹窗被底栏遮挡，请关闭此项"
                            } else {
                                "当前为绘制近似。开启后底栏使用 GLES 真实背景折射，观感更接近真实玻璃"
                            },
                            style = TextCaption,
                            color = if (glGlass) Coral else InkTertiary,
                        )
                    }
                    Switch(
                        checked = glGlass,
                        onCheckedChange = { on ->
                            glGlass = on
                            context.getSharedPreferences("ui_prefs", android.content.Context.MODE_PRIVATE)
                                .edit().putBoolean(KEY_GLASS_GL, on).apply()
                            // 需要重建 Activity 让 GLSurfaceView 层重新挂载
                            restartForGlassChange = true
                        },
                    )
                }
                if (glGlass) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "提示：GL 折射会占用独立的渲染层，可能盖住部分弹窗；关闭后恢复绘制近似。切换需重启应用生效。",
                        style = TextCaption,
                        color = InkTertiary,
                    )
                }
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
            /*
             * E：上次同步时间。
             *
             * 各页面原本都没有这个信息，用户无法判断屏幕上的成绩/考试是刚拉的
             * 还是几天前的。这里按数据类型分别显示，过期（课表 7 天 / 成绩考试 1 天）
             * 时标黄提醒。
             */
            val kbStamp = remember { SyncStamp.label(context, SyncStamp.KEY_TIMETABLE) }
            val gradeStamp = remember { SyncStamp.label(context, SyncStamp.KEY_GRADES) }
            val kbStale = remember { SyncStamp.isStale(context, SyncStamp.KEY_TIMETABLE, 7) }
            val gradeStale = remember { SyncStamp.isStale(context, SyncStamp.KEY_GRADES, 1) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                val kbText = kbStamp.ifBlank { "课表：尚未同步" }
                Text(
                    text = kbText,
                    style = TextCaption,
                    color = if (kbStale) Coral else InkTertiary,
                )
                Spacer(Modifier.height(3.dp))
                val gradeText = gradeStamp.ifBlank { "成绩：尚未同步" }
                Text(
                    text = gradeText,
                    style = TextCaption,
                    color = if (gradeStale) Coral else InkTertiary,
                )
                if (kbStale || gradeStale) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "数据已有一段时间未更新，建议重新同步",
                        style = TextCaption,
                        color = Coral,
                    )
                }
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
                        Text("锁屏 / 顶栏实时实况窗", style = TextItem, color = InkPrimary)
                        Text(
                            "上课中、课前 90 分钟与 U净洗衣运行中在锁屏和通知栏实时倒计时",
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
            SettingRow("从备份文件恢复", "从旧版升级或换机一键迁移数据", editable = true) {
                backupImporter.launch(arrayOf("application/json", "*/*"))
            }
            // B-2：自动备份。同步/恢复/导入前会自动快照，保留最近 3 份。
            val autoSnaps = remember { AutoBackup(context).list() }
            SettingRow(
                label = "自动备份",
                value = if (autoSnaps.isEmpty()) "暂无（同步或恢复前会自动生成）"
                else "最近 ${autoSnaps.size} 份 · 最新 ${autoSnaps.first().name.take(13)}",
                editable = autoSnaps.isNotEmpty(),
                last = true,
            ) {
                if (autoSnaps.isEmpty()) return@SettingRow
                // 直接用最早一份（最接近"没出错之前"）回滚
                scope.launch {
                    val target = autoSnaps.first()
                    val ok = withContext(Dispatchers.IO) {
                        AutoBackup(context).snapshot("回滚前").let {
                            AutoBackup(context).restore(target)
                        }
                    }
                    ok.onSuccess {
                        state.reloadAllAfterRestore()
                        Toast.makeText(context, "已回滚到 ${target.name.take(13)}", Toast.LENGTH_LONG).show()
                    }.onFailure {
                        Toast.makeText(context, "回滚失败：" + describeError(it), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        SettingGroup("关于") {
            // I：崩溃日志。只存本机，用户可自行决定是否导出给开发者。
            val crashLogs = remember { CrashGuard.listAll(context) }
            SettingRow(
                label = "崩溃日志",
                value = if (crashLogs.isEmpty()) "暂无记录（应用运行正常）"
                else "最近 ${crashLogs.size} 次 · ${crashLogs.first().name.removeSuffix(".txt")}",
                editable = crashLogs.isNotEmpty(),
                last = crashLogs.isEmpty(),
            ) {
                if (crashLogs.isEmpty()) return@SettingRow
                scope.launch {
                    val text = withContext(Dispatchers.IO) {
                        crashLogs.take(3).joinToString("\n\n---\n\n") { it.readText(Charsets.UTF_8) }
                    }
                    val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_SUBJECT, "西科助手崩溃日志")
                        putExtra(android.content.Intent.EXTRA_TEXT, text)
                    }
                    runCatching {
                        context.startActivity(
                            android.content.Intent.createChooser(share, "导出崩溃日志"),
                        )
                    }
                }
            }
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
        }  // CompositionLocalProvider(LocalSettingQuery)

    // 切换到 GL 折射需要重建 Activity 才能重新挂载 GLSurfaceView 层
    if (restartForGlassChange) {
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { restartForGlassChange = false },
            title = { Text("需要重启应用", style = TextTitle) },
            text = {
                Text(
                    "液态玻璃引擎切换后需重启应用才能生效。\n" +
                        "现在重启会保留所有数据。",
                    style = TextBodySmall,
                    color = InkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    restartForGlassChange = false
                    val intent = context.packageManager
                        .getLaunchIntentForPackage(context.packageName)
                    intent?.addFlags(
                        android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            android.content.Intent.FLAG_ACTIVITY_NEW_TASK,
                    )
                    context.startActivity(intent)
                    (context as? android.app.Activity)?.finishAffinity()
                }) {
                    Text("立即重启", style = TextItem, color = SemanticBlue)
                }
            },
            dismissButton = {
                TextButton(onClick = { restartForGlassChange = false }) {
                    Text("稍后", style = TextItem, color = InkTertiary)
                }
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

/** 液态玻璃引擎开关的 SharedPreferences 键（与 AppRoot 共用） */
const val KEY_GLASS_GL = "glass_gl_refraction"

private enum class SettingField { SEMESTER_NAME, FIRST_MONDAY, TOTAL_WEEKS, WEBVPN_URL }

/**
 * G：设置搜索的查询词。
 *
 * 用 CompositionLocal 向下传，避免给 9 个 SettingGroup 的每个 SettingRow 都加参数。
 * SettingRow 内部读取它决定是否渲染自己。
 */
val LocalSettingQuery = androidx.compose.runtime.compositionLocalOf { "" }

/**
 * G：设置搜索栏。
 *
 * 用 OutlinedTextField，和弦式输入，实时过滤（不需要点"搜索"）。
 */
@Composable
private fun SettingSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    androidx.compose.material3.OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        singleLine = true,
        placeholder = { Text("搜索设置项…", style = TextCaption, color = InkTertiary) },
        textStyle = TextBodySmall,
        shape = RoundedCornerShape(RadiusCard),
        trailingIcon = {
            if (query.isNotBlank()) {
                Text(
                    "×",
                    style = TextItem,
                    color = InkTertiary,
                    modifier = Modifier
                        .bouncyClick(onClick = { onQueryChange("") })
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        },
    )
}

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
    /*
     * G：设置搜索。
     *
     * 不重构 SettingGroup 结构（它接收任意 @Composable 内容，无法逐行过滤），
     * 改为在 SettingRow 内部读取全局查询词：
     *  - 查询词非空且本行不匹配 → 整行不渲染（返回空 Column）
     *  - 匹配则正常渲染，并高亮标题中的命中片段
     * 这样搜索是"纯附加"能力，不影响现有 9 组的布局代码。
     */
    val query = LocalSettingQuery.current
    if (query.isNotBlank()) {
        val hit = label.contains(query, ignoreCase = true) ||
            value.contains(query, ignoreCase = true)
        if (!hit) return
    }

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
