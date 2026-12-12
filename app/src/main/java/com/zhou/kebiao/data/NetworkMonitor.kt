package com.zhou.kebiao.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * 网络状态监测（D-1）。
 *
 * ## 为什么需要
 * 全项目原本没有任何 `ConnectivityManager` 使用。断网时用户点同步/刷新，
 * 要等 15–22 秒超时才报错（`ChaoxingApi` 的超时设置），期间只看到转圈。
 *
 * 现在：
 *  - 断网时顶部显示持久细条「当前无网络」
 *  - 需要网络的按钮可据此置灰，避免发起注定失败的请求
 *  - 网络恢复时细条自动消失
 *
 * ## 实现要点
 * 用 `registerDefaultNetworkCallback` 监听默认网络（API 24+，本项目 minSdk 26 安全）。
 * 回调在 Binder 线程，通过 Compose 的 `mutableStateOf` 切到主线程更新。
 */
object NetworkMonitor {

    /**
     * 当前是否可用（有网络且能上网）。
     *
     * 注意用 `NET_CAPABILITY_VALIDATED` 而不只是 `INTERNET`：
     * 连上 WiFi 但需要认证的公共网络（校园网登录页）有 INTERNET 但未 VALIDATED，
     * 这种情况实际发不出请求，应当判为不可用。
     */
    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true // 拿不到服务时乐观放行，不要误伤
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}

/**
 * Compose 里订阅网络状态。
 *
 * 用法：
 * ```
 * val online by rememberOnlineState()
 * if (!online) InlineNotice("当前无网络 · 部分功能不可用", tone = NoticeTone.Warning)
 * ```
 *
 * 返回 `State<Boolean>`，网络变化会自动触发重组。
 */
@Composable
fun rememberOnlineState(): androidx.compose.runtime.State<Boolean> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(NetworkMonitor.isOnline(context)) }

    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                state.value = NetworkMonitor.isOnline(context)
            }

            override fun onLost(network: Network) {
                // onLost 之后 activeNetwork 可能还没更新，用同一判断兜底
                state.value = NetworkMonitor.isOnline(context)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                caps: NetworkCapabilities,
            ) {
                state.value = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
        }
        runCatching { cm?.registerDefaultNetworkCallback(callback) }
        onDispose {
            runCatching { cm?.unregisterNetworkCallback(callback) }
        }
    }
    return state
}