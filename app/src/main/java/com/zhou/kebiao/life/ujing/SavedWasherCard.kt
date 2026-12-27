package com.zhou.kebiao.life.ujing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhou.kebiao.ui.theme.ElevationCard
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.ShadowSoft
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.UrgentFill
import com.zhou.kebiao.ui.theme.UrgentText

@Composable
internal fun SavedWasherCard(
    washer: SavedWasher,
    busy: Boolean,
    onOrder: () -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
) {
    val free = washer.lastAvailable
    val badgeBg = when {
        washer.lastRefreshFailed || free == false -> UrgentFill
        free == true -> NextCourseFill
        else -> SurfaceMuted
    }
    val badgeColor = when {
        washer.lastRefreshFailed || free == false -> UrgentText
        else -> InkPrimary
    }
    val cachedStatus = washer.cachedStatusLabel
    val badgeText = if (washer.lastRefreshFailed) "刷新失败" else cachedStatus ?: "待刷新"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = washer.displayTitle,
                style = TextItem,
                color = InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onOrder, enabled = !busy, modifier = Modifier.sizeIn(minHeight = 48.dp)) {
                Text("选模式", style = TextCaption.copy(fontWeight = FontWeight.Bold))
            }
        }
        Text(
            text = listOf(washer.storeName, UjingModuleType.label(washer.moduleType))
                .filter { it.isNotBlank() }.joinToString(" · "),
            style = TextCaption,
            color = InkSecondary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = badgeText,
            style = TextCaption.copy(fontWeight = FontWeight.Bold),
            color = badgeColor,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(badgeBg)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        val details = buildList {
            if (washer.lastRefreshFailed) add(cachedStatus?.let { "上次状态：$it" } ?: "暂无已知状态")
            if (washer.lastCheckedAt.isNotBlank()) add("上次查询 ${washer.lastCheckedAt}")
        }.joinToString(" · ")
        if (details.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(details, style = TextCaption, color = InkSecondary)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onRename, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                Text("重命名", style = TextCaption, color = SemanticBlue)
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onRemove,
                colors = ButtonDefaults.textButtonColors(contentColor = InkSecondary),
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Text("移除", style = TextCaption)
            }
        }
    }
}
