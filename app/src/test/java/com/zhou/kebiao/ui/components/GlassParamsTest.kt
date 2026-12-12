package com.zhou.kebiao.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 液态玻璃光学参数的回归测试。
 *
 * 参数来源：`liquid-glass.js` 的 14 套 WebGL2 预设。原引擎是真实折射着色器，
 * 本项目 minSdk 26 无法移植 GLSL，但**参数语义必须保持一致** ——
 * 否则后续按场景挑预设时（capsule / segment / toggle / fab）会对不上原来的观感。
 *
 * 这里锁定三个最常用预设的数值，防止被无意识地改掉。
 */
class GlassParamsTest {

    @Test
    fun `capsule 预设与上游一致`() {
        // 上游：bevel:17, refr:26, mag:0.06, disp:0.15, frost:0.12, tint:[1,1,1,0.10]
        val p = GlassParams.Capsule
        assertEquals(17f, p.bevel, 0.001f)
        assertEquals(26f, p.refr, 0.001f)
        assertEquals(0.06f, p.mag, 0.001f)
        assertEquals(0.15f, p.disp, 0.001f)
        assertEquals(0.12f, p.frost, 0.001f)
        assertEquals(0.10f, p.tintAlpha, 0.001f)
    }

    @Test
    fun `segment 预设与上游一致`() {
        // 上游：bevel:12, refr:16, mag:0.10, disp:0.06, frost:0, tint:[1,1,1,0.18]
        val p = GlassParams.Segment
        assertEquals(12f, p.bevel, 0.001f)
        assertEquals(16f, p.refr, 0.001f)
        assertEquals(0.10f, p.mag, 0.001f)
        assertEquals(0.06f, p.disp, 0.001f)
        assertEquals(0f, p.frost, 0.001f)
        assertEquals(0.18f, p.tintAlpha, 0.001f)
    }

    @Test
    fun `toggle 预设与上游一致`() {
        // 上游：bevel:15, refr:24, mag:0.12, disp:0.18, frost:0, tint:[1,1,1,0.10]
        val p = GlassParams.Toggle
        assertEquals(15f, p.bevel, 0.001f)
        assertEquals(24f, p.refr, 0.001f)
        assertEquals(0.12f, p.mag, 0.001f)
        assertEquals(0.18f, p.disp, 0.001f)
    }

    @Test
    fun `fab 预设磨砂最重`() {
        // 上游 fab 的 frost 是 14 套里最高的（0.20）
        assertTrue("fab 应是最柔的磨砂", GlassParams.Fab.frost >= GlassParams.Capsule.frost)
        assertEquals(0.20f, GlassParams.Fab.frost, 0.001f)
    }

    @Test
    fun `segment 的色散低于 capsule`() {
        // 分段条是静态切换控件，不需要强色散；底栏是视觉重点，可以更明显
        assertTrue(
            "segment 色散应低于 capsule",
            GlassParams.Segment.disp < GlassParams.Capsule.disp,
        )
    }

    @Test
    fun `toggle 色散最强`() {
        // 小尺寸控件靠色散提升质感（面积小，色散不会显得脏）
        assertTrue(
            "toggle 色散应高于 capsule",
            GlassParams.Toggle.disp > GlassParams.Capsule.disp,
        )
    }

    @Test
    fun `各预设互不相同`() {
        assertNotEquals(GlassParams.Capsule, GlassParams.Segment)
        assertNotEquals(GlassParams.Capsule, GlassParams.Toggle)
        assertNotEquals(GlassParams.Capsule, GlassParams.Fab)
    }

    @Test
    fun `默认参数等于 capsule`() {
        assertEquals(GlassParams.Capsule, GlassParams())
    }

    @Test
    fun `bevel 在合理范围内`() {
        // bevel 是边缘厚度（dp）。太小则玻璃像硬塑料，太大则整块都在折射
        listOf(GlassParams.Capsule, GlassParams.Segment, GlassParams.Toggle, GlassParams.Fab)
            .forEach { p ->
                assertTrue("bevel 应 ≥ 8dp，实际 ${p.bevel}", p.bevel >= 8f)
                assertTrue("bevel 应 ≤ 24dp，实际 ${p.bevel}", p.bevel <= 24f)
            }
    }

    @Test
    fun `光源默认来自上方`() {
        // lightY < 0 表示光从上方来，符合自然光照直觉
        assertTrue(GlassParams.Capsule.lightY < 0f)
    }
}