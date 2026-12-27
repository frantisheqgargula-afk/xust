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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import com.zhou.kebiao.life.parcel.ParcelPanel
import com.zhou.kebiao.life.quzhi.QzPanel
import com.zhou.kebiao.life.ujing.UjingPanel
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.components.LiquidSegmentedBar
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.components.liquidTabTransitionSpec
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.CardPadding
import com.zhou.kebiao.ui.theme.ElevationCard
import com.zhou.kebiao.ui.theme.HairlineWidth
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.PagePaddingH
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RadiusPill
import com.zhou.kebiao.ui.theme.RowLine
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.ShadowSoft
import com.zhou.kebiao.ui.theme.Space2
import com.zhou.kebiao.ui.theme.Space4
import com.zhou.kebiao.ui.theme.Space6
import com.zhou.kebiao.ui.theme.Space8
import com.zhou.kebiao.ui.theme.Space12
import com.zhou.kebiao.ui.theme.Space16
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextPageTitle
import com.zhou.kebiao.ui.theme.TouchTargetMin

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
    val moduleState = rememberSaveableStateHolder()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Canvas),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PagePaddingH, end = PagePaddingH, top = Space12, bottom = Space4),
        ) {
            Text("校园生活", style = TextPageTitle, color = InkPrimary)
            Text(
                text = "喝水、洗衣、取件与宿舍服务",
                style = TextCaption,
                color = InkSecondary,
            )
        }

        // 三模块切换条
        LiquidSegmentedBar(
            items = listOf("趣智喝水", "U净洗衣", parcelLabel),
            selectedIndex = selectedSubTab,
            onSelect = onSelectSubTab,
            modifier = Modifier.padding(horizontal = PagePaddingH, vertical = Space6),
        )

        AnimatedContent(
            targetState = selectedSubTab,
            transitionSpec = { liquidTabTransitionSpec(targetState > initialState) },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "life_subtab",
        ) { sub ->
            moduleState.SaveableStateProvider(sub) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                ) {
                    when (sub) {
                        LIFE_TAB_UJING -> UjingPanel()
                        LIFE_TAB_PARCEL -> ParcelPanel(state = state)
                        else -> QzPanel()
                    }
                    QuickLaunchSection(
                        onOpenWeWork = {
                            if (!launchAnyPackage(context, WEWORK_PACKAGES)) {
                                Toast.makeText(context, "请安装企业微信，再在工作台查询宿舍费用", Toast.LENGTH_LONG).show()
                            }
                        },
                        onOpenYunDaRen = {
                            if (!launchAnyPackage(context, YUNDAREN_PACKAGES)) {
                                Toast.makeText(context, "请安装云达人，再使用校园浴室服务", Toast.LENGTH_LONG).show()
                            }
                        },
                    )
                    Spacer(Modifier.height(LocalBottomBarClearance.current + Space16))
                }
            }
        }
    }
}

@Composable
private fun QuickLaunchSection(
    onOpenWeWork: () -> Unit,
    onOpenYunDaRen: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = PagePaddingH)) {
        Row(
            modifier = Modifier.padding(start = Space4, top = Space16, bottom = Space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = Space4, height = Space12)
                    .clip(RoundedCornerShape(Space2))
                    .background(SemanticBlue)
            )
            Spacer(Modifier.width(Space8))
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
                subtitle = "到企业微信工作台查询或充值",
                onClick = onOpenWeWork,
            )
            HorizontalDivider(
                color = RowLine,
                thickness = HairlineWidth,
                modifier = Modifier.padding(start = CardPadding),
            )
            QuickLaunchRow(
                badge = "洗澡",
                title = "云达人 · 校园浴室洗澡",
                subtitle = "在云达人使用校园浴室服务",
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
            .heightIn(min = TouchTargetMin)
            .bouncyClick(onClick = onClick)
            .padding(horizontal = CardPadding, vertical = Space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(RadiusPill))
                .background(NextCourseFill)
                .padding(horizontal = Space8, vertical = Space6),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badge,
                style = TextCaption.copy(fontWeight = FontWeight.Bold),
                color = SemanticBlue,
            )
        }
        Spacer(Modifier.width(Space12))
        Column(Modifier.weight(1f)) {
            Text(title, style = TextItem, color = InkPrimary)
            Spacer(Modifier.height(Space2))
            Text(subtitle, style = TextCaption, color = InkSecondary)
        }
        Spacer(Modifier.width(Space8))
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
