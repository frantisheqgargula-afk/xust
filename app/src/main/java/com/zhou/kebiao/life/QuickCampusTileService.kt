package com.zhou.kebiao.life

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.zhou.kebiao.MainActivity
import com.zhou.kebiao.life.parcel.ParcelStore
import com.zhou.kebiao.ui.TAB_LIFE
import java.io.File

/**
 * 通知栏下拉快捷开关：一键打开「快递取件与身份码」。
 */
class ParcelQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val pendingCount = runCatching {
            ParcelStore(File(applicationContext.filesDir, "parcel_state.json")).load().pendingItems.size
        }.getOrDefault(0)

        tile.state = if (pendingCount > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (pendingCount > 0) "待取 $pendingCount 件" else "一键亮身份码"
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        launchToLifeTab(this, LIFE_TAB_PARCEL, 5201)
    }
}

/**
 * 通知栏下拉快捷开关：一键打开「趣智喝水 / U净洗衣」。
 */
class WaterWasherQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.state = Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = "喝水 · 洗衣"
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        launchToLifeTab(this, LIFE_TAB_QUZHI, 5202)
    }
}

@Suppress("DEPRECATION")
private fun launchToLifeTab(service: TileService, lifeSubTab: Int, requestCode: Int) {
    val intent = Intent(service, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_LIFE)
        putExtra(MainActivity.EXTRA_LIFE_SUBTAB, lifeSubTab)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val pi = PendingIntent.getActivity(
            service,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        service.startActivityAndCollapse(pi)
    } else {
        service.startActivityAndCollapse(intent)
    }
}
