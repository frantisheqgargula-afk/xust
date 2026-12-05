package com.zhou.kebiao.ui

import android.content.Context
import com.zhou.kebiao.ui.theme.AppThemeStyle
import com.zhou.kebiao.ui.theme.DarkModeOption

/**
 * 界面外观与同步设置的本地偏好。与业务 JSON 分开存，不被同步覆盖。
 */
class UiPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)

    var gridRowHeightDp: Int
        get() = prefs.getInt(KEY_GRID_ROW_HEIGHT, DEFAULT_GRID_ROW_HEIGHT_DP)
        set(value) {
            prefs.edit().putInt(KEY_GRID_ROW_HEIGHT, value).apply()
        }

    var classReminderEnabled: Boolean
        get() = prefs.getBoolean(KEY_CLASS_REMINDER, DEFAULT_CLASS_REMINDER_ENABLED)
        set(value) {
            prefs.edit().putBoolean(KEY_CLASS_REMINDER, value).apply()
        }

    var webVpnEnabled: Boolean
        get() = prefs.getBoolean(KEY_WEBVPN_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_WEBVPN_ENABLED, value).apply()
        }

    var webVpnUrl: String
        get() = prefs.getString(KEY_WEBVPN_URL, DEFAULT_WEBVPN_URL)
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_WEBVPN_URL
        set(value) {
            prefs.edit().putString(KEY_WEBVPN_URL, value.trim().ifBlank { DEFAULT_WEBVPN_URL }).apply()
        }

    var includeElectivesInGpa: Boolean
        get() = prefs.getBoolean(KEY_INCLUDE_ELECTIVES, true)
        set(value) {
            prefs.edit().putBoolean(KEY_INCLUDE_ELECTIVES, value).apply()
        }

    var includeRetakeInGpa: Boolean
        get() = prefs.getBoolean(KEY_INCLUDE_RETAKE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_INCLUDE_RETAKE, value).apply()
        }

    /** 课表网格是否隐藏非本周课程（默认开启，界面更清爽）。 */
    var hideInactiveCourses: Boolean
        get() = prefs.getBoolean(KEY_HIDE_INACTIVE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HIDE_INACTIVE, value).apply()
        }

    var themeStyle: AppThemeStyle
        get() {
            val raw = prefs.getString(KEY_THEME_STYLE, AppThemeStyle.ICE_BLUE.name)
            return AppThemeStyle.entries.firstOrNull { it.name == raw } ?: AppThemeStyle.ICE_BLUE
        }
        set(value) {
            prefs.edit().putString(KEY_THEME_STYLE, value.name).apply()
        }

    var darkModeOption: DarkModeOption
        get() {
            val raw = prefs.getString(KEY_DARK_MODE, DarkModeOption.SYSTEM.name)
            return DarkModeOption.entries.firstOrNull { it.name == raw } ?: DarkModeOption.SYSTEM
        }
        set(value) {
            prefs.edit().putString(KEY_DARK_MODE, value.name).apply()
        }

    /** 课表卡片不透明度（65–100，配合自定义壁纸使用）。 */
    var cardOpacityPercent: Int
        get() = prefs.getInt(KEY_CARD_OPACITY, DEFAULT_CARD_OPACITY_PERCENT)
        set(value) {
            prefs.edit().putInt(KEY_CARD_OPACITY, value).apply()
        }

    var autoMuteEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_MUTE_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_MUTE_ENABLED, value).apply()
        }

    var autoMuteSilent: Boolean
        get() = prefs.getBoolean(KEY_AUTO_MUTE_SILENT, false)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_MUTE_SILENT, value).apply()
        }

    var liveCapsuleEnabled: Boolean
        get() = prefs.getBoolean(KEY_LIVE_CAPSULE_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_LIVE_CAPSULE_ENABLED, value).apply()
        }

    var ignoredUpdateTag: String
        get() = prefs.getString(KEY_IGNORED_UPDATE_TAG, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_IGNORED_UPDATE_TAG, value.trim()).apply()
        }

    var lastUpdateCheckMs: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MS, value).apply()
        }

    companion object {
        const val MIN_GRID_ROW_HEIGHT_DP = 54
        const val MAX_GRID_ROW_HEIGHT_DP = 90
        const val DEFAULT_GRID_ROW_HEIGHT_DP = 62
        const val GRID_ROW_HEIGHT_STEP_DP = 4

        const val MIN_CARD_OPACITY_PERCENT = 65
        const val MAX_CARD_OPACITY_PERCENT = 100
        const val DEFAULT_CARD_OPACITY_PERCENT = 90

        const val DEFAULT_CLASS_REMINDER_ENABLED = true
        const val DEFAULT_WEBVPN_URL = "https://webvpn.xust.edu.cn/"

        private const val KEY_GRID_ROW_HEIGHT = "grid_row_height_dp"
        private const val KEY_CLASS_REMINDER = "class_reminder_enabled"
        private const val KEY_WEBVPN_ENABLED = "webvpn_enabled"
        private const val KEY_WEBVPN_URL = "webvpn_url"
        private const val KEY_INCLUDE_ELECTIVES = "gpa_include_electives"
        private const val KEY_INCLUDE_RETAKE = "gpa_include_retake"
        private const val KEY_HIDE_INACTIVE = "hide_inactive_courses"
        private const val KEY_THEME_STYLE = "theme_style"
        private const val KEY_DARK_MODE = "dark_mode_option"
        private const val KEY_CARD_OPACITY = "card_opacity_percent"
        private const val KEY_AUTO_MUTE_ENABLED = "auto_mute_enabled"
        private const val KEY_AUTO_MUTE_SILENT = "auto_mute_silent"
        private const val KEY_LIVE_CAPSULE_ENABLED = "live_capsule_enabled"
        private const val KEY_IGNORED_UPDATE_TAG = "ignored_update_tag"
        private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
    }
}
