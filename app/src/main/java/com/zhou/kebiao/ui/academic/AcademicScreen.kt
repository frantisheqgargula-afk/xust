package com.zhou.kebiao.ui.academic

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zhou.kebiao.chaoxing.ChaoxingScreen
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.components.LiquidSegmentedBar
import com.zhou.kebiao.ui.components.liquidTabTransitionSpec
import com.zhou.kebiao.ui.exams.ExamsScreen
import com.zhou.kebiao.ui.grades.GradesScreen
import com.zhou.kebiao.ui.theme.Canvas

const val ACADEMIC_SUB_CHAOXING = 0
const val ACADEMIC_SUB_GRADES = 1
const val ACADEMIC_SUB_EXAMS = 2
const val ACADEMIC_SUB_ROOMS = 3

/**
 * 学业中心：顶部四段切换「作业」「成绩」「考试」「空教室」，底部导航保持清爽 5 栏。
 */
@Composable
fun AcademicScreen(
    state: AppState,
    selectedSubTab: Int,
    onSelectSubTab: (Int) -> Unit,
    onRequestSyncGrades: () -> Unit,
    onRequestSyncExams: () -> Unit,
) {
    val pendingHwCount = state.chaoxingState.pendingHomeworks.size
    val hwLabel = if (pendingHwCount > 0) "作业($pendingHwCount)" else "作业"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Canvas),
    ) {
        LiquidSegmentedBar(
            items = listOf(hwLabel, "成绩", "考试", "空教室"),
            selectedIndex = selectedSubTab,
            onSelect = onSelectSubTab,
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 2.dp),
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(
                targetState = selectedSubTab,
                transitionSpec = { liquidTabTransitionSpec(targetState > initialState) },
                label = "academic_subtab",
                modifier = Modifier.fillMaxSize(),
            ) { sub ->
                when (sub) {
                    ACADEMIC_SUB_GRADES -> GradesScreen(
                        state = state,
                        onRequestSync = onRequestSyncGrades,
                    )
                    ACADEMIC_SUB_EXAMS -> ExamsScreen(
                        state = state,
                        onRequestSync = onRequestSyncExams,
                    )
                    ACADEMIC_SUB_ROOMS -> EmptyRoomScreen(state = state)
                    else -> ChaoxingScreen(state = state)
                }
            }
        }
    }
}
