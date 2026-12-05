package com.zhou.kebiao.data

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 成绩与考试的本地 JSON 存储，风格与 TimetableStore 保持一致。
 * 数据只存在应用私有目录，绝不上传。
 */
class GradeStore(private val file: File) {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun load(): GradeBook {
        if (!file.exists()) return GradeBook()
        return runCatching { json.decodeFromString<GradeBook>(file.readText()) }
            .getOrDefault(GradeBook())
    }

    fun save(book: GradeBook) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(book))
    }

    fun clear() {
        file.delete()
    }
}

class ExamStore(private val file: File) {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun load(): ExamSchedule {
        if (!file.exists()) return ExamSchedule()
        return runCatching { json.decodeFromString<ExamSchedule>(file.readText()) }
            .getOrDefault(ExamSchedule())
    }

    fun save(schedule: ExamSchedule) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(schedule))
    }

    fun clear() {
        file.delete()
    }
}
