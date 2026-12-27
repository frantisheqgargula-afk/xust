package com.zhou.kebiao.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    private val vpnSwitch = SettingSearchItem("校外 WebVPN 模式", listOf("校外登录"), "switch")
    private val vpnAddress = SettingSearchItem("WebVPN 入口地址", listOf("webvpn.example.edu"), "edit")
    private val darkMode = SettingSearchItem("深浅模式", listOf("跟随系统", "浅色", "深色"), "segments")
    private val opacity = SettingSearchItem("课程卡片不透明度", listOf("70%", "背景图"), "slider")

    private fun groups(hasWallpaper: Boolean = false) = listOf<SettingSearchGroup<String>>(
        SettingSearchGroup("外观与主题", listOf(darkMode) + listOfNotNull(opacity.takeIf { hasWallpaper })),
        SettingSearchGroup("教务同步与校外网络", listOf(vpnSwitch, vpnAddress)),
        SettingSearchGroup("学期", emptyList()),
    )

    private fun search(query: String, hasWallpaper: Boolean = false) =
        filterSettings(groups(hasWallpaper), settingQueryTerms(query))

    @Test
    fun `空白查询展示非空分组并保持原顺序`() {
        val result = search(" \n\t\u3000", hasWallpaper = true)
        assertEquals(listOf("外观与主题", "教务同步与校外网络"), result.map { it.title })
        assertEquals(listOf(darkMode, opacity), result[0].items)
        assertEquals(listOf(vpnSwitch, vpnAddress), result[1].items)
    }

    @Test
    fun `忽略大小写并以多个词精确到相应设置及其内容`() {
        assertEquals(listOf(vpnAddress), search("  webvpn\u3000入口 ").single().items)
        assertEquals(listOf(vpnAddress), search("EXAMPLE.EDU").single().items)
        assertEquals(listOf(vpnSwitch), search("webvpn 登录").single().items)
    }

    @Test
    fun `分组词可与设置词组合但不同设置的词不串联`() {
        assertEquals(listOf(vpnSwitch, vpnAddress), search("教务同步").single().items)
        assertEquals(listOf(vpnAddress), search("教务同步 入口").single().items)
        assertTrue(search("入口 登录").isEmpty())
    }

    @Test
    fun `选项标签可搜索且隐藏的滑块不会匹配`() {
        assertEquals(listOf(darkMode), search("深色").single().items)
        assertEquals(listOf(opacity), search("不透明度 70%", hasWallpaper = true).single().items)
        assertTrue(search("70%").isEmpty())
    }

    @Test
    fun `仅有空分组或没有匹配词返回同一个空结果`() {
        assertTrue(search("学期").isEmpty())
        assertTrue(search("不存在的设置").isEmpty())
    }
}
