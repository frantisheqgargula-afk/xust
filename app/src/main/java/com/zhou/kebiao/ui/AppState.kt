package com.zhou.kebiao.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.zhou.kebiao.chaoxing.ChaoxingSavedState
import com.zhou.kebiao.chaoxing.ChaoxingStore
import com.zhou.kebiao.data.Course
import com.zhou.kebiao.data.CreditPlanConfig
import com.zhou.kebiao.data.CreditPlanStore
import com.zhou.kebiao.life.parcel.ParcelSavedState
import com.zhou.kebiao.life.parcel.ParcelStore
import com.zhou.kebiao.data.ExamItem
import com.zhou.kebiao.data.ExamSchedule
import com.zhou.kebiao.data.ExamStore
import com.zhou.kebiao.data.LoadResult
import com.zhou.kebiao.data.GradeBook
import com.zhou.kebiao.data.GradeItem
import com.zhou.kebiao.data.GradeStore
import com.zhou.kebiao.data.Timetable
import com.zhou.kebiao.data.TimetableStore
import com.zhou.kebiao.data.defaultTimetable
import com.zhou.kebiao.data.firstMondayDate
import com.zhou.kebiao.data.mergeSyncedExams
import com.zhou.kebiao.data.normalized
import com.zhou.kebiao.data.weekOf
import com.zhou.kebiao.data.withCourseAdded
import com.zhou.kebiao.data.withCourseRemoved
import com.zhou.kebiao.data.withCourseReplaced
import com.zhou.kebiao.data.withFirstMonday
import com.zhou.kebiao.data.withPeriodTime
import com.zhou.kebiao.data.withSemesterName
import com.zhou.kebiao.data.withTotalWeeks
import com.zhou.kebiao.notify.HomeworkReminder
import com.zhou.kebiao.parser.ParseResult
import com.zhou.kebiao.parser.PdfTextExtractor
import com.zhou.kebiao.parser.TimetableParser
import com.zhou.kebiao.ui.theme.AppThemeStyle
import com.zhou.kebiao.ui.theme.DarkModeOption
import com.zhou.kebiao.web.EmptyRoomCache
import com.zhou.kebiao.web.EmptyRoomStore
import com.zhou.kebiao.widget.WidgetRefresher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 全 App 唯一的状态：管理课表、成绩与绩点、考试安排、主题外观与同步偏好。
 */
/**
 * 全屏作业流程状态，由 AppRoot 以覆盖层渲染（不受底部导航栏与子标签挤压）。
 */
data class WorkFlowState(
    val session: com.zhou.kebiao.chaoxing.WorkSession,
    val autoMode: Boolean = false,
)

/**
 * 数据损坏提示。
 *
 * 出现在字段解析失败、且原文件已保留为 `.corrupted-时间.json` 时。
 * 这类事故必须显式告知用户 —— 校园工具最怕的是一学期数据"悄悄消失"。
 *
 * @param label      哪个数据（"课表" / "成绩" …）
 * @param backupPath 备份文件绝对路径，便于用户手动找回
 * @param reason     解析失败原因
 */
data class CorruptionNotice(
    val label: String,
    val backupPath: String,
    val reason: String,
) {
    val hasBackup: Boolean get() = backupPath.isNotBlank()
}

class AppState(
    private val context: Context,
    private val store: TimetableStore,
    private val gradeStore: GradeStore = GradeStore(File(context.filesDir, "grades.json")),
    private val examStore: ExamStore = ExamStore(File(context.filesDir, "exams.json")),
    private val chaoxingStore: ChaoxingStore = ChaoxingStore(File(context.filesDir, "chaoxing_state.json")),
    private val parcelStore: ParcelStore = ParcelStore(File(context.filesDir, "parcel_state.json")),
    private val creditPlanStore: CreditPlanStore = CreditPlanStore(File(context.filesDir, "credit_plan.json")),
    private val emptyRoomStore: EmptyRoomStore = EmptyRoomStore(File(context.filesDir, "empty_rooms.json")),
) {
    /**
     * 课表。初始为默认值，真实数据在 [hydrate] 里异步载入后回填。
     *
     * 为什么不在构造函数同步 load：`AppState` 由 `remember{}` 在主线程创建，
     * 原先要连续同步读 8 个 JSON 文件（课表/成绩/考试/学习通/取件/学分/空教室 + 偏好），
     * 冷启动首帧被磁盘 IO + JSON 解析阻塞。现在改成先给默认值，IO 线程载入后回填。
     */
    var timetable by mutableStateOf(defaultTimetable().normalized())
        private set

    var gradeBook by mutableStateOf(GradeBook())
        private set

    var examSchedule by mutableStateOf(ExamSchedule())
        private set

    var chaoxingState by mutableStateOf(ChaoxingSavedState())
        private set

    var parcelState by mutableStateOf(ParcelSavedState())
        private set

    var creditPlan by mutableStateOf(CreditPlanConfig())
        private set

    var emptyRoomCache by mutableStateOf(EmptyRoomCache())
        private set

    /** 是否已完成首次数据载入。UI 可用它避免在数据到位前展示"空态"。 */
    var hydrated by mutableStateOf(false)
        private set

    /**
     * 损坏数据的提示事件（一次性消费）。
     *
     * 出现在这里而不是直接 Toast：损坏是需要用户重视的事故
     * （课表文件解析失败 → 已保留备份），必须由 UI 用显式弹窗告知。
     */
    var corruptionNotice by mutableStateOf<CorruptionNotice?>(null)
        private set

    fun dismissCorruptionNotice() {
        corruptionNotice = null
    }

    /**
     * 异步载入全部持久化数据。应在 `LaunchedEffect` 里以 `Dispatchers.IO` 调用一次。
     *
     * 每个 store 独立处理：一个文件损坏不影响其它文件的载入。
     */
    suspend fun hydrate() = withContext(Dispatchers.IO) {
        // ---- 课表（最重要，损坏要提示）----
        when (val r = store.loadResult()) {
            is LoadResult.Loaded -> timetable = r.value.normalized()
            LoadResult.Missing -> Unit // 正常首启，保持默认
            is LoadResult.Corrupted -> {
                timetable = defaultTimetable().normalized()
                corruptionNotice = CorruptionNotice(
                    label = "课表",
                    backupPath = r.backup?.absolutePath.orEmpty(),
                    reason = r.reason,
                )
            }
        }
        /*
         * 真实课表载入后必须重算当前周。
         *
         * currentWeek 的初值是用「默认课表」算的（totalWeeks=16），
         * 异步载入后若不重算，第 16 周之后会被 coerceIn(1, 16) 永远钉在 16。
         * 真机现象：清理后台再进课表页，显示停在 16 周而不是本周。
         */
        refreshCurrentWeek()

        // ---- 其余数据：损坏时静默回退（这些可从服务器重新同步，风险较低）----
        gradeBook = runCatching { gradeStore.load() }.getOrDefault(GradeBook())
        examSchedule = runCatching { examStore.load() }.getOrDefault(ExamSchedule())
        chaoxingState = runCatching { chaoxingStore.load() }.getOrDefault(ChaoxingSavedState())
        parcelState = runCatching { parcelStore.load() }.getOrDefault(ParcelSavedState())
        creditPlan = runCatching { creditPlanStore.load() }.getOrDefault(CreditPlanConfig())
        emptyRoomCache = runCatching { emptyRoomStore.load() }.getOrDefault(EmptyRoomCache())

        hydrated = true
    }

    /** 按当前课表重新计算「本周」并夹到合法范围。 */
    private fun refreshCurrentWeek() {
        currentWeek = weekOf(timetable.firstMondayDate(), LocalDate.now())
            .coerceIn(1, timetable.totalWeeks)
    }

    /**
     * 作业答题会话：非 null 时由 AppRoot 以**全屏覆盖层**渲染。
     *
     * 为什么放到 AppState 而不是 ChaoxingScreen 内部：
     * 初版把答题页塞在 AcademicScreen 的子标签内容区，结果被顶部的标签行挤压、
     * 底部被悬浮玻璃导航栏遮挡，操作按钮点不到。全屏页必须画在 Scaffold 内容之上。
     */
    var workFlow by mutableStateOf<WorkFlowState?>(null)
        private set

    fun openWorkFlow(session: com.zhou.kebiao.chaoxing.WorkSession, autoMode: Boolean) {
        workFlow = WorkFlowState(session = session, autoMode = autoMode)
    }

    fun updateWorkFlow(transform: (WorkFlowState) -> WorkFlowState) {
        workFlow = workFlow?.let(transform)
    }

    fun closeWorkFlow() {
        workFlow = null
    }

    private val prefs = UiPrefs(context)

    var gridRowHeightDp by mutableIntStateOf(
        prefs.gridRowHeightDp.coerceIn(
            UiPrefs.MIN_GRID_ROW_HEIGHT_DP,
            UiPrefs.MAX_GRID_ROW_HEIGHT_DP,
        )
    )
        private set

    fun setGridRowHeight(dp: Int) {
        val next = dp.coerceIn(UiPrefs.MIN_GRID_ROW_HEIGHT_DP, UiPrefs.MAX_GRID_ROW_HEIGHT_DP)
        if (next == gridRowHeightDp) return
        prefs.gridRowHeightDp = next
        gridRowHeightDp = next
    }

    var classReminderEnabled by mutableStateOf(prefs.classReminderEnabled)
        private set

    fun setClassReminder(enabled: Boolean) {
        if (enabled == classReminderEnabled) return
        prefs.classReminderEnabled = enabled
        classReminderEnabled = enabled
    }

    var webVpnEnabled by mutableStateOf(prefs.webVpnEnabled)
        private set

    fun updateWebVpnEnabled(enabled: Boolean) {
        if (enabled == webVpnEnabled) return
        prefs.webVpnEnabled = enabled
        webVpnEnabled = enabled
    }

    var webVpnUrl by mutableStateOf(prefs.webVpnUrl)
        private set

    fun updateWebVpnUrl(url: String) {
        val clean = url.trim().ifBlank { UiPrefs.DEFAULT_WEBVPN_URL }
        if (clean == webVpnUrl) return
        prefs.webVpnUrl = clean
        webVpnUrl = clean
    }

    var includeElectivesInGpa by mutableStateOf(prefs.includeElectivesInGpa)
        private set

    fun updateIncludeElectivesInGpa(include: Boolean) {
        if (include == includeElectivesInGpa) return
        prefs.includeElectivesInGpa = include
        includeElectivesInGpa = include
    }

    var includeRetakeInGpa by mutableStateOf(prefs.includeRetakeInGpa)
        private set

    fun updateIncludeRetakeInGpa(include: Boolean) {
        if (include == includeRetakeInGpa) return
        prefs.includeRetakeInGpa = include
        includeRetakeInGpa = include
    }

    var hideInactiveCourses by mutableStateOf(prefs.hideInactiveCourses)
        private set

    fun updateHideInactiveCourses(hide: Boolean) {
        if (hide == hideInactiveCourses) return
        prefs.hideInactiveCourses = hide
        hideInactiveCourses = hide
    }

    var themeStyle by mutableStateOf(prefs.themeStyle)
        private set

    fun updateThemeStyle(style: AppThemeStyle) {
        if (style == themeStyle) return
        prefs.themeStyle = style
        themeStyle = style
    }

    var darkModeOption by mutableStateOf(prefs.darkModeOption)
        private set

    fun updateDarkMode(option: DarkModeOption) {
        if (option == darkModeOption) return
        prefs.darkModeOption = option
        darkModeOption = option
    }

    var cardOpacityPercent by mutableIntStateOf(
        prefs.cardOpacityPercent.coerceIn(
            UiPrefs.MIN_CARD_OPACITY_PERCENT,
            UiPrefs.MAX_CARD_OPACITY_PERCENT,
        )
    )
        private set

    fun updateCardOpacityPercent(percent: Int) {
        val next = percent.coerceIn(UiPrefs.MIN_CARD_OPACITY_PERCENT, UiPrefs.MAX_CARD_OPACITY_PERCENT)
        if (next == cardOpacityPercent) return
        prefs.cardOpacityPercent = next
        cardOpacityPercent = next
    }

    var autoMuteEnabled by mutableStateOf(prefs.autoMuteEnabled)
        private set

    fun setAutoMute(enabled: Boolean) {
        if (enabled == autoMuteEnabled) return
        prefs.autoMuteEnabled = enabled
        autoMuteEnabled = enabled
    }

    var autoMuteSilent by mutableStateOf(prefs.autoMuteSilent)
        private set

    fun setAutoMuteSilentMode(silent: Boolean) {
        if (silent == autoMuteSilent) return
        prefs.autoMuteSilent = silent
        autoMuteSilent = silent
    }

    var liveCapsuleEnabled by mutableStateOf(prefs.liveCapsuleEnabled)
        private set

    fun setLiveCapsule(enabled: Boolean) {
        if (enabled == liveCapsuleEnabled) return
        prefs.liveCapsuleEnabled = enabled
        liveCapsuleEnabled = enabled
    }

    /** 课表背景图变更版本号，用于驱动页面重新加载本地壁纸。 */
    var wallpaperRevision by mutableIntStateOf(0)
        private set

    var cachedWallpaperBitmap by mutableStateOf<ImageBitmap?>(null)
        private set

    private var cachedWallpaperRev = -1

    fun wallpaperFile(): File = File(context.filesDir, "timetable_bg.jpg")

    val hasWallpaper: Boolean
        get() {
            // 读取 wallpaperRevision 以便 Compose 跟踪状态变化
            wallpaperRevision
            return wallpaperFile().exists()
        }

    /** 将磁盘课表壁纸解码并缓存到内存中，避免每次切回「课表」Tab 时重复解码造成掉帧。 */
    suspend fun loadWallpaperIfNeeded(): ImageBitmap? {
        if (cachedWallpaperRev == wallpaperRevision) return cachedWallpaperBitmap
        val rev = wallpaperRevision
        val decoded = withContext(Dispatchers.IO) {
            val f = wallpaperFile()
            if (f.exists()) {
                runCatching { BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() }.getOrNull()
            } else {
                null
            }
        }
        cachedWallpaperBitmap = decoded
        cachedWallpaperRev = rev
        return decoded
    }

    suspend fun saveWallpaper(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxDim / sample > 1600) sample *= 2

            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return@withContext false

            val target = wallpaperFile()
            FileOutputStream(target).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
            bitmap.recycle()
            withContext(Dispatchers.Main) {
                wallpaperRevision++
            }
            true
        }.getOrDefault(false)
    }

    fun clearWallpaper() {
        wallpaperFile().delete()
        cachedWallpaperBitmap = null
        cachedWallpaperRev = -1
        wallpaperRevision++
    }

    var currentWeek by mutableStateOf(
        weekOf(timetable.firstMondayDate(), LocalDate.now()).coerceIn(1, timetable.totalWeeks)
    )
        private set

    var importing by mutableStateOf(false)
        private set

    var importError by mutableStateOf<String?>(null)

    private val extractor: PdfTextExtractor by lazy { PdfTextExtractor(context) }

    val todayWeek: Int
        get() = weekOf(timetable.firstMondayDate(), LocalDate.now())

    // ---------- 周次 ----------

    fun showWeek(week: Int) {
        currentWeek = week.coerceIn(1, timetable.totalWeeks)
    }

    fun showNextWeek() = showWeek(currentWeek + 1)

    fun showPreviousWeek() = showWeek(currentWeek - 1)

    fun jumpToTodayWeek() {
        showWeek(todayWeek.coerceIn(1, timetable.totalWeeks))
    }

    // ---------- 课表导入 ----------

    suspend fun importPdf(uri: Uri) {
        importing = true
        importError = null
        try {
            val parsed = withContext(Dispatchers.IO) {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext null
                val fragments = stream.use { extractor.extract(it) }
                TimetableParser().parse(fragments)
            }
            if (parsed == null) {
                importError = "这个文件读不了"
                return
            }
            when (val outcome = timetable.afterImport(parsed)) {
                is ImportOutcome.Rejected -> importError = outcome.reason
                is ImportOutcome.Applied -> saveTimetable(outcome.timetable)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            importError = "这个文件读不了"
        } finally {
            importing = false
        }
    }

    fun dismissImportError() {
        importError = null
    }

    fun importParsed(parsed: ParseResult): String? =
        when (val outcome = timetable.afterImport(parsed)) {
            is ImportOutcome.Rejected -> outcome.reason
            is ImportOutcome.Applied -> {
                saveTimetable(outcome.timetable)
                null
            }
        }

    // ---------- 课表编辑 ----------

    fun addCourse(course: Course) = saveTimetable(timetable.withCourseAdded(course))

    fun replaceCourse(index: Int, course: Course) =
        saveTimetable(timetable.withCourseReplaced(index, course))

    fun setCourseColor(index: Int, color: Int?) {
        val course = timetable.courses.getOrNull(index) ?: return
        if (course.customColor == color) return
        replaceCourse(index, course.copy(customColor = color))
    }

    fun removeCourse(index: Int) = saveTimetable(timetable.withCourseRemoved(index))

    fun setPeriodTime(period: Int, start: String, end: String) =
        saveTimetable(timetable.withPeriodTime(period, start, end))

    fun setSemesterName(name: String) = saveTimetable(timetable.withSemesterName(name))

    fun setFirstMonday(iso: String) = saveTimetable(timetable.withFirstMonday(iso))

    fun setTotalWeeks(weeks: Int) {
        saveTimetable(timetable.withTotalWeeks(weeks))
        showWeek(currentWeek)
    }

    // ---------- 成绩与绩点 ----------

    fun replaceGrades(items: List<GradeItem>) {
        val next = GradeBook(items = items, updatedAt = nowStamp())
        gradeStore.save(next)
        gradeBook = next
    }

    fun clearGrades() {
        gradeStore.clear()
        gradeBook = GradeBook()
    }

    // ---------- 考试安排 ----------

    fun replaceSyncedExams(synced: List<ExamItem>) {
        val merged = mergeSyncedExams(examSchedule.items, synced)
        saveExams(ExamSchedule(items = merged, updatedAt = nowStamp()))
    }

    fun addOrUpdateExam(exam: ExamItem) {
        val exists = examSchedule.items.any { it.id == exam.id }
        val updated = if (exists) {
            examSchedule.items.map { if (it.id == exam.id) exam else it }
        } else {
            examSchedule.items + exam
        }
        saveExams(examSchedule.copy(items = updated, updatedAt = nowStamp()))
    }

    fun removeExam(id: String) {
        saveExams(examSchedule.copy(items = examSchedule.items.filterNot { it.id == id }))
    }

    fun clearExams() {
        examStore.clear()
        examSchedule = ExamSchedule()
        WidgetRefresher.refreshAll(context)
    }

    // ---------- 超星学习通作业与任务点 ----------

    fun updateChaoxingState(next: ChaoxingSavedState) {
        chaoxingStore.save(next)
        chaoxingState = next
        HomeworkReminder.reschedule(context.applicationContext, next)
        WidgetRefresher.refreshAll(context)
    }

    // ---------- 快递取件码 ----------

    fun updateParcelState(next: ParcelSavedState) {
        parcelStore.save(next)
        parcelState = next
        WidgetRefresher.refreshAll(context)
    }

    fun reloadParcelState() {
        parcelState = parcelStore.load()
    }

    // ---------- 培养方案学分与空教室 ----------

    fun updateCreditPlan(next: CreditPlanConfig) {
        creditPlanStore.save(next)
        creditPlan = next
    }

    fun updateEmptyRoomCache(next: EmptyRoomCache) {
        emptyRoomStore.save(next)
        emptyRoomCache = next
    }

    /** 恢复本地备份后重新加载全部内存状态与偏好设置。 */
    fun reloadAllAfterRestore() {
        timetable = (store.load() ?: defaultTimetable()).normalized()
        gradeBook = gradeStore.load()
        examSchedule = examStore.load()
        chaoxingState = chaoxingStore.load()
        parcelState = parcelStore.load()
        creditPlan = creditPlanStore.load()
        emptyRoomCache = emptyRoomStore.load()

        gridRowHeightDp = prefs.gridRowHeightDp.coerceIn(
            UiPrefs.MIN_GRID_ROW_HEIGHT_DP,
            UiPrefs.MAX_GRID_ROW_HEIGHT_DP,
        )
        classReminderEnabled = prefs.classReminderEnabled
        webVpnEnabled = prefs.webVpnEnabled
        webVpnUrl = prefs.webVpnUrl
        includeElectivesInGpa = prefs.includeElectivesInGpa
        includeRetakeInGpa = prefs.includeRetakeInGpa
        hideInactiveCourses = prefs.hideInactiveCourses
        themeStyle = prefs.themeStyle
        darkModeOption = prefs.darkModeOption
        cardOpacityPercent = prefs.cardOpacityPercent.coerceIn(
            UiPrefs.MIN_CARD_OPACITY_PERCENT,
            UiPrefs.MAX_CARD_OPACITY_PERCENT,
        )
        autoMuteEnabled = prefs.autoMuteEnabled
        autoMuteSilent = prefs.autoMuteSilent
        liveCapsuleEnabled = prefs.liveCapsuleEnabled

        currentWeek = weekOf(timetable.firstMondayDate(), LocalDate.now()).coerceIn(1, timetable.totalWeeks)
        HomeworkReminder.reschedule(context.applicationContext, chaoxingState)
        WidgetRefresher.refreshAll(context)
    }

    private fun saveTimetable(next: Timetable) {
        val safe = next.normalized()
        store.save(safe)
        timetable = safe
        WidgetRefresher.refreshAll(context)
    }

    private fun saveExams(next: ExamSchedule) {
        examStore.save(next)
        examSchedule = next
        WidgetRefresher.refreshAll(context)
    }

    private fun nowStamp(): String =
        LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
}
