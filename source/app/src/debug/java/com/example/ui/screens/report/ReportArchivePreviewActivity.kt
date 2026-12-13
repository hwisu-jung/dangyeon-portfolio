package com.example.ui.screens.report

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.example.data.local.entity.ReportInsight
import com.example.data.ai.ReportPayload
import com.example.data.ai.ReportTone
import kotlinx.serialization.json.Json
import com.example.ui.theme.YakSokDMTheme
import java.time.ZonedDateTime

/** Debug-only in-memory fixture screen. Never reads or writes the user's database. */
class ReportArchivePreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var period by rememberSaveable { mutableStateOf(ArchivePeriod.WEEK) }
            val now = remember { ZonedDateTime.now() }
            val reports = remember {
                listOf(90, 70, 40, null).mapIndexed { index, score ->
                    ReportInsight(id = index.toLong(), score = score, periodDays = 7,
                        type = if (index == 1) "GROUNDED_REPORT_PREVIEW" else "통합 리포트 미리보기",
                        actionPlan = if (index == 1) Json.encodeToString(GroundedReportUiModel.serializer(),
                            GroundedReportUiModel(periodDays = 7, headline = "미리보기 검증 리포트",
                                summary = "상세 열기 동작을 확인하는 테스트 데이터입니다.", totalRecordCount = 0,
                                evidence = emptyList(), actions = emptyList(), doctorQuestions = emptyList(),
                                doctorBriefText = "테스트 데이터", missingRecordTypes = emptyList(), checkedNumbers = emptyList()))
                        else Json.encodeToString(ReportPayload.serializer(), ReportPayload(
                            tone = ReportTone.ENCOURAGE, urgentDomain = null, findings = emptyList(),
                            metric1 = null, metric2 = null, tips = emptyList(),
                            interpretation = "상세 열기 동작을 확인하는 테스트 데이터입니다.")),
                        timestamp = now.minusMinutes(index.toLong()).toInstant().toEpochMilli(),
                        title = listOf("주간 건강 요약", "생활 리듬 확인", "건강 기록을 함께 살펴봐요", "기본 리포트")[index],
                        summary = if (index == 3) "" else "최근 기록을 바탕으로 혈당과 수면, 생활 습관을 확인했어요. ".repeat(index + 1))
                }
            }
            YakSokDMTheme {
                Column {
                    Text("건강 리포트 서재 · 미리보기 데이터")
                    ReportArchiveContent(ArchiveLoadState.Loaded(reports), period, now, { period = it })
                }
            }
        }
    }
}
