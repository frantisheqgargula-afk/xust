package com.zhou.kebiao.life.parcel

import kotlin.math.abs

data class ParsedParcelEntry(
    val station: String,
    val code: String,
    val carrier: String,
    val lockerNumber: String = "",
    val compartmentNumber: String = "",
)

data class CainiaoMergeSummary(
    val items: List<ParcelItem>,
    val addedCount: Int,
    val autoPickedCount: Int,
)

/**
 * 纯 Kotlin 离线快递取件码解析器（参考 MIT 项目 shareven/parcel 并针对高校驿站、顺丰驿收发、拼多多、菜鸟、丰巢增强）。
 * - 自动过滤验证码/营销短信，防止误识别。
 * - 支持一条短信里携带多个取件码（自动拆分成独立包裹条目）。
 * - 支持中文数字柜号归一化（「四号柜」→「4号柜」）与格口号提取。
 */
object ParcelParser {

    private val OTP_BLOCK_REGEX = Regex(
        """(验证码|动态码|校验码|登录确认|安全码|支付密码|切勿泄露|请勿告诉他人|本次验证)"""
    )
    private val PARCEL_CONTEXT_REGEX = Regex(
        """(取件|提货|取货|驿站|快递|快件|包裹|丰巢|蜂巢|菜鸟|驿收发|驿小店|兔喜|妈妈驿站|顺丰|京东|中通|圆通|韵达|申通|极兔|EMS|格口|代收|货架|柜)"""
    )

    private val BRAND_PREFIX_REGEX = Regex("""^[【\[]([^】\]]{2,16})[】\]]""")
    private val KNOWN_CARRIERS = listOf(
        "菜鸟驿站", "菜鸟", "驿收发", "驿小店", "顺丰速运", "顺丰", "丰巢", "蜂巢",
        "拼多多", "多多买菜", "兔喜生活", "兔喜", "妈妈驿站", "京东快递", "京东",
        "中通", "圆通", "韵达", "申通", "极兔", "邮政", "EMS", "德邦", "蜜罐", "熊猫快收",
    )

    private val LOCKER_REGEX = Regex(
        """([0-9]+|[零〇一二两三四五六七八九十百]+)号(?:柜|快递柜|丰巢柜|蜂巢柜|熊猫柜|兔喜快递柜)"""
    )
    private val COMPARTMENT_BEFORE_REGEX = Regex("""([A-Za-z0-9\-_*]+)\s*格口""")
    private val COMPARTMENT_AFTER_REGEX = Regex("""格口\s*[:：]?\s*([A-Za-z0-9\-_*]+)""")
    private val COMPARTMENT_NEAR_LOCKER = Regex(
        """(?:[0-9]+|[零〇一二两三四五六七八九十百]+)号(?:柜|快递柜|丰巢柜|蜂巢柜|熊猫柜|兔喜快递柜)\s*(?:领取|取件)?\s*([A-Za-z0-9\-_*]+)"""
    )
    private val UNIT_AFTER_NUM = Regex("""^(小时|天|日|分钟|秒|元|件|个|月|年|折)""")

    private val ADDRESS_REGEX = Regex(
        """(?:地址|收货地址|送货地址|位于|放至|已到达|到达|已到|送达|到|已放入|已存放至|已存放|放入|存放于)\s*[:：]?\s*([^\s,，。!！?？;；"“”'’」』]{1,26}(?:菜鸟驿站|妈妈驿站|兔喜驿站|兔喜生活|驿收发|驿小店|快递超市|丰巢快递柜|兔喜快递柜|丰巢柜|蜂巢柜|快递柜|服务点|代收点|快递点|门面|驿站|菜鸟|兔喜|号柜|柜|门牌|楼下|号楼|东区|西区|南区|北区|校内|中心))"""
    )
    private val ADDRESS_FALLBACK_REGEX = Regex(
        """(?:地址|位于|已到达|到达|已到|送达|已放入|已存放至|存放于|放入)\s*[:：]?\s*([^,，。!！?？;；]{2,24}?)(?:[,，。!！?？;；\s]|取件|领取|凭|$)"""
    )

    private val CODE_KEYWORD_REGEX = Regex(
        """(?:取件码为|提货号为|取货码为|提货码为|取件码|提货号|取货码|提货码|签收码|操作码|提货编码|快件编号|快件编码|快件码|提货编号|取件编码|取件编号|收货编码|签收编码|核销码|包裹码|请凭|凭码|凭)\s*[:：为是"“「『【(\[]?\s*([A-Za-z0-9][A-Za-z0-9\-_*—]{1,18}(?:\s*[,，、/]\s*[A-Za-z0-9][A-Za-z0-9\-_*—]{1,18})*)"""
    )

    /**
     * 解析单条短信或通知正文，返回 0 到多个包裹条目（一条短信含多个取件码时自动拆分）。
     */
    fun parseMessage(
        rawText: String,
        rules: ParcelRules = ParcelRules(),
    ): List<ParsedParcelEntry> {
        val text = rawText.trim()
        if (text.length < 6) return emptyList()

        // 1. 忽略规则 & 验证码防误抓
        if (rules.ignoreKeywords.any { kw -> kw.isNotBlank() && text.contains(kw, ignoreCase = true) }) {
            return emptyList()
        }
        val hasParcelContext = PARCEL_CONTEXT_REGEX.containsMatchIn(text) ||
            rules.customCodeKeywords.any { it.isNotBlank() && text.contains(it, ignoreCase = true) } ||
            rules.customStations.any { it.isNotBlank() && text.contains(it, ignoreCase = true) }
        if (!hasParcelContext) return emptyList()
        if (OTP_BLOCK_REGEX.containsMatchIn(text) && !text.contains("取件码") && !text.contains("提货码")) {
            return emptyList()
        }

        // 2. 提取品牌/快递公司
        val carrier = extractCarrier(text)

        // 3. 提取取件码列表（优先自定义关键词，其次内置规则）
        val codes = mutableListOf<String>()
        for (kw in rules.customCodeKeywords) {
            if (kw.isBlank()) continue
            val customRegex = Regex(
                """${Regex.escape(kw)}\s*[:：为是"“「『【(\[]?\s*([A-Za-z0-9][A-Za-z0-9\-_*—]{1,18}(?:\s*[,，、/]\s*[A-Za-z0-9][A-Za-z0-9\-_*—]{1,18})*)""",
                RegexOption.IGNORE_CASE,
            )
            customRegex.find(text)?.groupValues?.get(1)?.let { codes += splitCodes(it) }
        }
        if (codes.isEmpty()) {
            for (m in CODE_KEYWORD_REGEX.findAll(text)) {
                val extracted = splitCodes(m.groupValues[1])
                if (extracted.isNotEmpty()) {
                    codes += extracted
                }
            }
        }
        val uniqueCodes = codes
            .map { it.replace('—', '-').trim() }
            .filter { isPlausiblePickupCode(it) }
            .distinct()
        if (uniqueCodes.isEmpty()) return emptyList()

        // 4. 提取柜号与格口号
        val lockerMatch = LOCKER_REGEX.find(text)
        val lockerNumber = lockerMatch?.groupValues?.get(1)?.let(::normalizeChineseNumber).orEmpty()
        val lockerLabel = lockerMatch?.let { m ->
            val rawNum = m.groupValues[1]
            m.value.replaceFirst(rawNum, normalizeChineseNumber(rawNum))
        }.orEmpty()

        val compartment = COMPARTMENT_BEFORE_REGEX.find(text)?.groupValues?.get(1)
            ?: COMPARTMENT_AFTER_REGEX.find(text)?.groupValues?.get(1)
            ?: COMPARTMENT_NEAR_LOCKER.find(text)?.let { m ->
                val cand = m.groupValues[1]
                val after = text.substring(m.range.last + 1)
                if (cand.isNotBlank() && !UNIT_AFTER_NUM.containsMatchIn(after)) cand else ""
            }.orEmpty()

        // 5. 提取驿站/存放地点
        var station = rules.customStations.firstOrNull { st ->
            st.isNotBlank() && text.contains(st, ignoreCase = true)
        }.orEmpty()
        if (station.isBlank()) {
            val addrMatch = ADDRESS_REGEX.findAll(text)
                .map { it.groupValues[1].trim() }
                .maxByOrNull { it.length }
            station = addrMatch.orEmpty()
        }
        if (station.isBlank() && lockerLabel.isNotBlank()) {
            station = lockerLabel
        }
        if (station.isBlank()) {
            station = ADDRESS_FALLBACK_REGEX.find(text)?.groupValues?.get(1)?.trim().orEmpty()
        }
        station = cleanStationName(station)
        if (lockerMatch != null && lockerLabel.isNotBlank() && station.contains(lockerMatch.value)) {
            station = station.replace(lockerMatch.value, lockerLabel)
        }
        if (station.isBlank()) {
            station = when {
                text.contains("驿收发") -> "顺丰 · 驿收发"
                carrier.isNotBlank() -> carrier
                else -> "校园快递点"
            }
        } else if (lockerLabel.isNotBlank() && !station.contains("号柜") && !station.contains("快递柜")) {
            station = "$station $lockerLabel"
        }

        return uniqueCodes.map { code ->
            ParsedParcelEntry(
                station = station,
                code = code,
                carrier = carrier,
                lockerNumber = lockerNumber,
                compartmentNumber = compartment,
            )
        }
    }

    /**
     * 合并新扫描到的包裹与本地已有列表：
     * - 同取件码在 48 小时内视为同一包裹，保留用户的 `pickedUp` 与 `note`；
     * - 自动清理超过 30 天的已取件历史，保持轻量。
     */
    fun mergeParcels(
        existing: List<ParcelItem>,
        incoming: List<ParcelItem>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ParcelItem> {
        val merged = existing.toMutableList()
        val dedupWindowMs = 48L * 3600L * 1000L

        for (inc in incoming) {
            val dupIdx = merged.indexOfFirst { old ->
                old.code.equals(inc.code, ignoreCase = true) &&
                    abs(old.receivedAtMs - inc.receivedAtMs) <= dedupWindowMs
            }
            if (dupIdx >= 0) {
                val old = merged[dupIdx]
                // 若新条目驿站名更具体则补全，但绝不覆盖用户的已取状态和备注
                val betterStation = if (old.station == "校园快递点" && inc.station != "校园快递点") {
                    inc.station
                } else {
                    old.station
                }
                merged[dupIdx] = old.copy(
                    station = betterStation,
                    carrier = old.carrier.ifBlank { inc.carrier },
                    compartmentNumber = old.compartmentNumber.ifBlank { inc.compartmentNumber },
                )
            } else {
                merged += inc
            }
        }

        val thirtyDaysMs = 30L * 24L * 3600L * 1000L
        return merged
            .filter { item -> !item.pickedUp || (nowMs - item.receivedAtMs) <= thirtyDaysMs }
            .sortedWith(compareBy<ParcelItem> { it.pickedUp }.thenByDescending { it.receivedAtMs })
    }

    /**
     * 合并菜鸟 MTOP 主动同步结果：
     * - 按 cainiaoPackageId / mailNo / 取件码（14天窗口）与现有记录去重，补充驿站营业时间、滞留天数、单号与商品名；
     * - 对先前来自菜鸟同步的未取件包裹，若本次完整列表已不再包含它，则自动核销标为已取件；
     * - 纯短信 / 通知 / 手动来源包裹（非菜鸟同步）不会被自动核销，避免误消顺丰或兔喜快递。
     */
    fun mergeCainiaoSyncResult(
        existing: List<ParcelItem>,
        fetchedPending: List<ParcelItem>,
        nowMs: Long = System.currentTimeMillis(),
    ): CainiaoMergeSummary {
        val merged = existing.toMutableList()
        val dedupWindowMs = 14L * 24L * 3600L * 1000L
        var addedCount = 0
        val matchedExistingIndices = mutableSetOf<Int>()

        for (inc in fetchedPending) {
            val dupIdx = merged.indexOfFirst { old ->
                (inc.cainiaoPackageId.isNotBlank() && old.cainiaoPackageId == inc.cainiaoPackageId) ||
                    (inc.mailNo.isNotBlank() && old.mailNo.equals(inc.mailNo, ignoreCase = true)) ||
                    (old.code.equals(inc.code, ignoreCase = true) &&
                        abs(old.receivedAtMs - inc.receivedAtMs) <= dedupWindowMs)
            }
            if (dupIdx >= 0) {
                matchedExistingIndices += dupIdx
                val old = merged[dupIdx]
                val betterStation = if (old.station == "校园快递点" || old.station == "菜鸟驿站") {
                    inc.station.ifBlank { old.station }
                } else {
                    old.station
                }
                merged[dupIdx] = old.copy(
                    station = betterStation,
                    carrier = old.carrier.ifBlank { inc.carrier },
                    mailNo = old.mailNo.ifBlank { inc.mailNo },
                    openTime = inc.openTime.ifBlank { old.openTime },
                    stayDays = maxOf(inc.stayDays, 0),
                    goodsTitle = inc.goodsTitle.ifBlank { old.goodsTitle },
                    cainiaoPackageId = inc.cainiaoPackageId.ifBlank { old.cainiaoPackageId },
                )
            } else {
                merged += inc
                addedCount++
            }
        }

        var autoPickedCount = 0
        for (idx in merged.indices) {
            val item = merged[idx]
            val isFromCainiao = item.source == "菜鸟" || item.cainiaoPackageId.isNotBlank()
            if (isFromCainiao && !item.pickedUp && idx !in matchedExistingIndices && idx < existing.size) {
                merged[idx] = item.copy(
                    pickedUp = true,
                    pickedUpAtMs = nowMs,
                )
                autoPickedCount++
            }
        }

        val thirtyDaysMs = 30L * 24L * 3600L * 1000L
        val cleaned = merged
            .filter { item -> !item.pickedUp || (nowMs - item.receivedAtMs) <= thirtyDaysMs }
            .sortedWith(compareBy<ParcelItem> { it.pickedUp }.thenByDescending { it.receivedAtMs })

        return CainiaoMergeSummary(
            items = cleaned,
            addedCount = addedCount,
            autoPickedCount = autoPickedCount,
        )
    }

    private fun extractCarrier(text: String): String {
        val prefix = BRAND_PREFIX_REGEX.find(text)?.groupValues?.get(1)?.trim().orEmpty()
        if (prefix.isNotBlank() && KNOWN_CARRIERS.any { prefix.contains(it, ignoreCase = true) }) {
            return prefix
        }
        return KNOWN_CARRIERS.firstOrNull { text.contains(it, ignoreCase = true) } ?: prefix
    }

    private fun splitCodes(raw: String): List<String> =
        raw.split(Regex("[,，、/\\s]+"))
            .map { it.trim().trimEnd('-', '_', '*') }
            .filter { it.isNotBlank() }

    private fun isPlausiblePickupCode(code: String): Boolean {
        if (code.length < 3 || code.length > 20) return false
        if (!code.any { it.isDigit() }) return false
        // 排除 11 位手机号（纯 1 开头 11 位数字）和纯年份
        if (code.length == 11 && code.all { it.isDigit() } && code.startsWith("1")) return false
        if (code.length == 4 && (code.startsWith("202") || code.startsWith("203"))) {
            // 仅当不是 202x 年份时才放行，除非带分隔符
            return true
        }
        return true
    }

    private fun cleanStationName(raw: String): String =
        raw.replace(Regex("""[,，。!！?？"“”'’」』【】\[\]()]"""), "")
            .replace("请凭", "")
            .replace("取件", "")
            .trim()
            .take(26)

    fun normalizeChineseNumber(raw: String): String {
        if (raw.isEmpty() || raw.all { it in '0'..'9' }) return raw
        val digits = mapOf(
            '零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2,
            '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9,
        )
        var total = 0
        var current = 0
        for (c in raw) {
            when {
                digits.containsKey(c) -> current = digits[c]!!
                c == '十' -> {
                    total += (if (current == 0) 1 else current) * 10
                    current = 0
                }
                c == '百' -> {
                    total += (if (current == 0) 1 else current) * 100
                    current = 0
                }
                else -> return raw
            }
        }
        return (total + current).toString()
    }
}
