package com.zhou.kebiao.chaoxing

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

val ChaoxingJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
    explicitNulls = false
}

@Serializable
data class ChaoxingProfile(
    val name: String = "",
    val school: String = "",
    val uid: String = "",
    val fid: String = "",
)

@Serializable
data class ChaoxingCourse(
    val courseId: String,
    val clazzId: String,
    val cpi: String,
    val name: String,
    val teacher: String = "",
    val ended: Boolean = false,
    val hidden: Boolean = false,
    val hwDone: Int? = null,
    val hwTotal: Int? = null,
    val taskDone: Int? = null,
    val taskTotal: Int? = null,
    val pendingSections: List<String> = emptyList(),
    val syncError: String = "",
) {
    val key: String get() = "$courseId:$clazzId"
    val taskRemaining: Int
        get() = if (taskDone != null && taskTotal != null) (taskTotal - taskDone).coerceAtLeast(0) else 0
}

@Serializable
data class ChaoxingHomework(
    val id: String,
    val courseId: String,
    val courseName: String,
    val title: String,
    val status: String = "",
    val detailUrl: String = "",
    val deadlineText: String = "",
    val deadlineIso: String = "",
    val startTimeText: String = "",
    val score: String = "",
    val questionCount: Int? = null,
    val fullScore: Int? = null,
) {
    val isPending: Boolean
        get() = ChaoxingParser.isHomeworkPending(status)

    fun deadlineDateTime(): LocalDateTime? {
        if (deadlineIso.isBlank()) return null
        return runCatching { LocalDateTime.parse(deadlineIso) }.getOrNull()
    }

    fun remainingMinutes(now: LocalDateTime = LocalDateTime.now()): Long? {
        val dt = deadlineDateTime() ?: return null
        return ChronoUnit.MINUTES.between(now, dt)
    }

    fun isOverdue(now: LocalDateTime = LocalDateTime.now()): Boolean {
        val rem = remainingMinutes(now) ?: return false
        return isPending && rem < 0
    }

    fun isUrgent(now: LocalDateTime = LocalDateTime.now()): Boolean {
        val rem = remainingMinutes(now) ?: return false
        return isPending && rem in 0..(48L * 60L)
    }

    fun countdownBadge(now: LocalDateTime = LocalDateTime.now()): String {
        if (!isPending) return status.ifBlank { "已完成" }
        val rem = remainingMinutes(now)
        return when {
            rem == null -> deadlineText.ifBlank { "待截止" }
            rem < 0 -> "已截止"
            rem < 60 -> "剩 ${rem.coerceAtLeast(1)} 分钟"
            rem < 24 * 60 -> "剩 ${rem / 60} 小时"
            else -> {
                val days = rem / (24 * 60)
                val hours = (rem % (24 * 60)) / 60
                if (days < 7 && hours > 0) "剩 ${days}天${hours}时" else "剩 ${days} 天"
            }
        }
    }
}

@Serializable
data class ChaoxingExam(
    val name: String,
    val timeText: String = "",
    val startIso: String = "",
    val endIso: String = "",
    val durationMin: String = "",
    val status: String = "",
    val answerStatus: String = "",
    val score: String = "",
    val mode: String = "",
)

@Serializable
data class ChaoxingNotice(
    val id: String,
    val title: String,
    val content: String = "",
    val sender: String = "",
    val sendTime: String = "",
    val unread: Boolean = false,
    val important: Boolean = false,
)

@Serializable
data class ChaoxingSavedState(
    val cookies: Map<String, String> = emptyMap(),
    val profile: ChaoxingProfile = ChaoxingProfile(),
    val courses: List<ChaoxingCourse> = emptyList(),
    val homeworks: List<ChaoxingHomework> = emptyList(),
    val exams: List<ChaoxingExam> = emptyList(),
    val notices: List<ChaoxingNotice> = emptyList(),
    val updatedAt: String = "",
    val ddlReminderEnabled: Boolean = true,
) {
    val isLoggedIn: Boolean get() = cookies.isNotEmpty()
    val monitoredCourses: List<ChaoxingCourse> get() = courses.filterNot { it.hidden }
    val hiddenCourseIds: Set<String> get() = courses.filter { it.hidden }.map { it.courseId }.toSet()
    val pendingHomeworks: List<ChaoxingHomework>
        get() = homeworks.filter { it.isPending && it.courseId !in hiddenCourseIds }
    val totalPendingTaskPoints: Int get() = monitoredCourses.sumOf { it.taskRemaining }
}

class ChaoxingStore(private val file: File) {
    fun load(): ChaoxingSavedState {
        if (!file.exists()) return ChaoxingSavedState()
        return runCatching {
            ChaoxingJson.decodeFromString(ChaoxingSavedState.serializer(), file.readText(Charsets.UTF_8))
        }.getOrDefault(ChaoxingSavedState())
    }

    fun save(state: ChaoxingSavedState) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(ChaoxingJson.encodeToString(state), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(ChaoxingJson.encodeToString(state), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
