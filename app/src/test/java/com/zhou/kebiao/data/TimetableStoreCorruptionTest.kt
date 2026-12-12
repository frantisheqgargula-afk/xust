package com.zhou.kebiao.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * B-1 回归测试：坏 JSON 不能静默丢数据。
 *
 * ## 事故背景
 * 旧实现 `runCatching { ... }.getOrNull()` 把「文件不存在」和「文件损坏」
 * 都变成 null，调用方一律当首次启动 → 回退默认课表。
 * 用户看到空课表，以为一学期数据没了，且没有任何提示或备份。
 */
class TimetableStoreCorruptionTest {

    private fun tempDir(): File =
        Files.createTempDirectory("xust-store-test").toFile().also { it.deleteOnExit() }

    @Test
    fun `文件不存在返回 Missing`() {
        val dir = tempDir()
        val store = TimetableStore(File(dir, "timetable.json"))
        assertTrue(store.loadResult() is LoadResult.Missing)
    }

    @Test
    fun `正常文件返回 Loaded`() {
        val dir = tempDir()
        val store = TimetableStore(File(dir, "timetable.json"))
        store.save(defaultTimetable())
        val r = store.loadResult()
        assertTrue("应为 Loaded，实际=$r", r is LoadResult.Loaded)
        // 默认课表可能没有课程，但总周数这类字段必须读回
        assertTrue((r as LoadResult.Loaded).value.totalWeeks > 0)
    }

    @Test
    fun `坏 JSON 返回 Corrupted 而不是静默 null`() {
        val dir = tempDir()
        val file = File(dir, "timetable.json")
        file.writeText("{ this is not valid json ][")

        val r = TimetableStore(file).loadResult()
        assertTrue("必须识别为损坏，实际=$r", r is LoadResult.Corrupted)
        // 兼容接口返回 null，但新代码应看 loadResult()
        assertNull(TimetableStore(file).load())
    }

    @Test
    fun `坏文件被保留为 corrupted 备份而不是删除`() {
        val dir = tempDir()
        val file = File(dir, "timetable.json")
        val original = "{ broken ][ content"
        file.writeText(original)

        val r = TimetableStore(file).loadResult() as LoadResult.Corrupted
        assertNotNull("应生成备份文件", r.backup)
        val backup = r.backup!!
        assertTrue("备份文件应存在", backup.exists())
        assertTrue("备份名应含 corrupted", backup.name.contains("corrupted"))
        assertEquals("备份内容应与原始损坏文件一致", original, backup.readText())

        // 原文件名不再存在（已被移走，避免下次再次踩到）
        assertFalse("原文件应已移走", file.exists())
    }

    @Test
    fun `Corrupted 携带可读原因`() {
        val dir = tempDir()
        val file = File(dir, "timetable.json")
        file.writeText("not json")
        val r = TimetableStore(file).loadResult() as LoadResult.Corrupted
        assertTrue("reason 不应为空", r.reason.isNotBlank())
    }

    @Test
    fun `备份保留后再次加载是 Missing 而非反复损坏`() {
        val dir = tempDir()
        val file = File(dir, "timetable.json")
        file.writeText("broken")
        TimetableStore(file).loadResult()  // 第一次：损坏，移走
        // 第二次：原文件已不存在 → Missing，不再重复生成备份
        assertTrue(TimetableStore(file).loadResult() is LoadResult.Missing)
    }

    @Test
    fun `原子保存不会留下 tmp 文件`() {
        val dir = tempDir()
        val file = File(dir, "timetable.json")
        val store = TimetableStore(file)
        store.save(defaultTimetable())
        store.save(defaultTimetable())  // 覆盖一次

        val leftovers = dir.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty()
        assertTrue("不应残留 .tmp 文件，实际=${leftovers.map { it.name }}", leftovers.isEmpty())
        assertTrue(file.exists())
    }

    @Test
    fun `保存后可原样读回`() {
        val dir = tempDir()
        val file = File(dir, "timetable.json")
        val store = TimetableStore(file)
        val original = defaultTimetable()
        store.save(original)
        val loaded = (store.loadResult() as LoadResult.Loaded).value
        assertEquals(original.courses.size, loaded.courses.size)
        assertEquals(original.totalWeeks, loaded.totalWeeks)
    }
}