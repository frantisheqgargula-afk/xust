package com.zhou.kebiao.life

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhou.kebiao.life.parcel.ParcelPanel
import com.zhou.kebiao.life.quzhi.QzPanel
import com.zhou.kebiao.life.ujing.UjingPanel
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.components.LiquidSegmentedBar
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.components.liquidTabTransitionSpec
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.Coral
import com.zhou.kebiao.ui.theme.ElevationCard
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RowLine
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.ShadowSoft
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextPageTitle

const val LIFE_TAB_QUZHI = 0
const val LIFE_TAB_UJING = 1
const val LIFE_TAB_PARCEL = 2

private val WEWORK_PACKAGES = listOf("com.tencent.wework")
private val YUNDAREN_PACKAGES = listOf(
    "com.jhj.cloudman",
    "com.jinghaojian.yundaren",
    "com.yundaren.app",
    "com.shaanxi.yundaren",
)

/**
 * 校园生活中心：
 * - 趣智校园喝水 / 热水（原生云端 4G + BLE 蓝牙协议）
 * - U净洗衣（原生扫码下单、官方支付宝支付、蓝牙启动与剩余倒计时）
 * - 快递取件（本地短信/通知自动提取取件码 + 淘宝/拼多多/微信驿收发身份码直达与顶栏置顶联动）
 * - 快捷直达：企业微信（宿舍电费/空调费）、云达人（校园洗澡）
 */
@Composable
fun LifeScreen(
    state: AppState,
    selectedSubTab: Int,
    onSelectSubTab: (Int) -> Unit,
) {
    val context = LocalContext.current
    val pendingParcelCount = state.parcelState.pendingItems.size
    val parcelLabel = if (pendingParcelCount > 0) "快递 ($pendingParcelCount)" else "快递取件"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Canvas)
            .verticalScroll(rememberScrollState()),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
        ) {
            Text("校园生活", style = TextPageTitle, color = InkPrimary)
            Text(
                text = "趣智喝水 · U净洗衣 · 快递取件 · 宿舍服务直达",
                style = TextCaption,
                color = InkTertiary,
            )
        }

        // 三模块切换条
        LiquidSegmentedBar(
            items = listOf("趣智喝水", "U净洗衣", parcelLabel),
            selectedIndex = selectedSubTab,
            onSelect = onSelectSubTab,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )

        AnimatedContent(
            targetState = selectedSubTab,
            transitionSpec = { liquidTabTransitionSpec(targetState > initialState) },
            label = "life_subtab",
        ) { sub ->
            when (sub) {
                LIFE_TAB_UJING -> UjingPanel()
                LIFE_TAB_PARCEL -> ParcelPanel(state = state)
                else -> QzPanel()
            }
        }

        // 宿舍电费 & 云达人洗澡快捷入口
        QuickLaunchSection(
            onOpenWeWork = {
                if (!launchAnyPackage(context, WEWORK_PACKAGES)) {
                    Toast.makeText(
                        context,
                        "未检测到「企业微信」，请先安装后在企业微信内充值宿舍电费/空调费",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            },
            onOpenYunDaRen = {
                if (!launchAnyPackage(context, YUNDAREN_PACKAGES)) {
                    Toast.makeText(
                        context,
                        "未检测到「云达人」App（该应用暂无公开协议，请先安装官方云达人洗澡）",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            },
        )

        Spacer(Modifier.height(LocalBottomBarClearance.current + 16.dp))
    }
}

@Composable
private fun QuickLaunchSection(
    onOpenWeWork: () -> Unit,
    onOpenYunDaRen: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Row(
            modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 3.5.dp, height = 12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Coral)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                "宿舍与洗澡快捷直达",
                style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = InkSecondary,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    ElevationCard,
                    RoundedCornerShape(RadiusCard),
                    ambientColor = ShadowSoft,
                    spotColor = ShadowSoft,
                )
                .clip(RoundedCornerShape(RadiusCard))
                .background(Surface),
        ) {
            QuickLaunchRow(
                badge = "电费",
                title = "企业微信 · 宿舍电费 / 空调费",
                subtitle = "西科大宿舍电费与空调费在企业微信工作台内查询充值",
                onClick = onOpenWeWork,
            )
            HorizontalDivider(
                color = RowLine,
                thickness = 1.dp,
                modifier = Modifier.padding(start = 14.dp),
            )
            QuickLaunchRow(
                badge = "洗澡",
                title = "云达人 · 校园浴室洗澡",
                subtitle = "一键跳转官方云达人（暂无开源协议，保留快捷入口）",
                onClick = onOpenYunDaRen,
            )
        }
    }
}

@Composable
private fun QuickLaunchRow(
    badge: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .bouncyClick(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(NextCourseFill)
                .padding(horizontal = 9.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badge,
                style = TextCaption.copy(fontWeight = FontWeight.Bold),
                color = SemanticBlue,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = TextItem, color = InkPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = TextCaption, color = InkTertiary)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = "打开 ›",
            style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
            color = SemanticBlue,
        )
    }
}

private fun launchAnyPackage(context: Context, candidates: List<String>): Boolean {
    val pm = context.packageManager
    for (pkg in candidates) {
        val intent = pm.getLaunchIntentForPackage(pkg) ?: continue
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
    return false
}
