package com.zhou.kebiao.ui.settings

/** 一个实际渲染项；搜索文本与渲染内容在同一处声明。 */
internal data class SettingSearchItem<T>(
    val title: String,
    val terms: List<String>,
    val content: T,
)

internal data class SettingSearchGroup<T>(
    val title: String,
    val items: List<SettingSearchItem<T>>,
)

private val settingQuerySeparator = Regex("[\\s\\p{Z}]+")

internal fun settingQueryTerms(query: String): List<String> =
    query.split(settingQuerySeparator).filterNot(String::isBlank)

/** 输入只包含当前可见的设置项。空分组不参与显示，也不会被算作命中。 */
internal fun <T> filterSettings(
    groups: List<SettingSearchGroup<T>>,
    queryTerms: List<String>,
): List<SettingSearchGroup<T>> = groups.mapNotNull { group ->
    val visibleItems = if (queryTerms.isEmpty()) group.items else group.items.filter { item ->
        queryTerms.all { term ->
            group.title.contains(term, ignoreCase = true) ||
                item.title.contains(term, ignoreCase = true) ||
                item.terms.any { it.contains(term, ignoreCase = true) }
        }
    }
    if (visibleItems.isEmpty()) null else group.copy(items = visibleItems)
}
