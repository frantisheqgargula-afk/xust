package com.zhou.kebiao

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.zhou.kebiao.data.TimetableStore
import com.zhou.kebiao.data.CrashGuard
import com.zhou.kebiao.life.LIFE_TAB_PARCEL
import com.zhou.kebiao.life.LIFE_TAB_QUZHI
import com.zhou.kebiao.life.LIFE_TAB_UJING
import com.zhou.kebiao.notify.LiveCapsuleNotifier
import com.zhou.kebiao.ui.AppRoot
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.TAB_ACADEMIC
import com.zhou.kebiao.ui.TAB_LIFE
import com.zhou.kebiao.ui.TAB_TODAY
import com.zhou.kebiao.ui.academic.ACADEMIC_SUB_CHAOXING
import com.zhou.kebiao.ui.theme.课表Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {

    private var requestedTab by mutableIntStateOf(TAB_TODAY)
    private var requestedAcademicSubTab by mutableIntStateOf(ACADEMIC_SUB_CHAOXING)
    private var requestedLifeSubTab by mutableIntStateOf(LIFE_TAB_QUZHI)
    private var tabSignal by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // I：尽可能早地安装崩溃捕获。放在 super.onCreate 之后、
        // setContent 之前，能覆盖绝大多数运行期崩溃。
        CrashGuard.install(applicationContext)
        readTabFromIntent(intent)
        enableEdgeToEdge()
        setContent {
            val state = remember {
                val app = applicationContext
                AppState(app, TimetableStore(File(app.filesDir, "timetable.json")))
            }
            var resolvedDark by remember { mutableStateOf(false) }

            LaunchedEffect(resolvedDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (resolvedDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (resolvedDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                )
            }

            课表Theme(
                style = state.themeStyle,
                darkMode = state.darkModeOption,
                onDarkResolved = { resolvedDark = it },
            ) {
                AppRoot(
                    state = state,
                    requestedTab = requestedTab,
                    requestedAcademicSubTab = requestedAcademicSubTab,
                    requestedLifeSubTab = requestedLifeSubTab,
                    tabSignal = tabSignal,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch(Dispatchers.IO) {
            LiveCapsuleNotifier.refreshFromDisk(applicationContext)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readTabFromIntent(intent)
    }

    private fun readTabFromIntent(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_SHORTCUT_TARGET)) {
            "parcel" -> {
                requestedTab = TAB_LIFE
                requestedLifeSubTab = LIFE_TAB_PARCEL
                tabSignal++
                return
            }
            "ujing" -> {
                requestedTab = TAB_LIFE
                requestedLifeSubTab = LIFE_TAB_UJING
                tabSignal++
                return
            }
            "quzhi" -> {
                requestedTab = TAB_LIFE
                requestedLifeSubTab = LIFE_TAB_QUZHI
                tabSignal++
                return
            }
            "homework" -> {
                requestedTab = TAB_ACADEMIC
                requestedAcademicSubTab = ACADEMIC_SUB_CHAOXING
                tabSignal++
                return
            }
        }
        val tab = intent?.getIntExtra(EXTRA_INITIAL_TAB, -1) ?: -1
        if (tab >= 0) {
            requestedTab = tab
            val sub = intent?.getIntExtra(EXTRA_ACADEMIC_SUBTAB, -1) ?: -1
            if (sub >= 0) {
                requestedAcademicSubTab = sub
            }
            val lifeSub = intent?.getIntExtra(EXTRA_LIFE_SUBTAB, -1) ?: -1
            if (lifeSub >= 0) {
                requestedLifeSubTab = lifeSub
            }
            tabSignal++
        }
    }

    companion object {
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
        const val EXTRA_ACADEMIC_SUBTAB = "extra_academic_subtab"
        const val EXTRA_LIFE_SUBTAB = "extra_life_subtab"
        const val EXTRA_SHORTCUT_TARGET = "extra_shortcut_target"
    }
}
