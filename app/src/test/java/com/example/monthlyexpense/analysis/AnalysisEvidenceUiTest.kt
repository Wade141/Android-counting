package com.example.monthlyexpense.analysis

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.ui.AnalysisEvidenceCard
import com.example.monthlyexpense.ui.ExpenseAppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class) @Config(sdk=[35],qualifiers="w360dp-h800dp",application=android.app.Application::class)
class AnalysisEvidenceUiTest {
    @get:Rule(order=0) val isolation:org.junit.rules.TestRule=com.example.monthlyexpense.ui.ComposeDispatcherIsolationRule()
    @get:Rule(order=1) val compose=createComposeRule()
    private val range=DateRange(LocalDate.parse("2026-10-01"),LocalDate.parse("2026-10-22"))
    private val meta=EvidenceMetadata("snapshot",range,"Asia/Shanghai",ExpenseScope.ALL,2)
    @Test fun filteredSummaryShowsEveryRestrictionAlongsideItsAmount() {
        val filter=AnalysisFilter(range,"午餐",setOf("food"),setOf(AnalysisSource.WECHAT_AUTO),10000,30000)
        val evidence=AnalysisEvidence("E1","summarize_expenses","snapshot","汇总",EvidencePayload.Summary(meta.copy(filters=listOf(filter)),GroupBy.NONE,
            SummaryResult(2,12345,emptyList())))
        compose.setContent { ExpenseAppTheme { AnalysisEvidenceCard(evidence) } }
        compose.onNodeWithText("关键词：午餐").assertExists()
        compose.onNodeWithText("分类标识：food").assertExists()
        compose.onNodeWithText("来源：微信自动记账").assertExists()
        compose.onNodeWithText("单笔金额：至少 100.00 元；至多 300.00 元").assertExists()
        compose.onNodeWithText("仅代表以下筛选条件的结果",substring=true).assertExists()
    }
    @Test fun comparisonDistinguishesTheTwoSetsOfFilters() {
        val second=DateRange(range.start.minusMonths(1),range.endInclusive.minusMonths(1))
        val filters=listOf(AnalysisFilter(range,"first"),AnalysisFilter(second,"second"))
        val summary=SummaryResult(1,100,emptyList())
        val evidence=AnalysisEvidence("E1","compare_periods","snapshot","比较",EvidencePayload.Comparison(meta.copy(filters=filters),
            ComparisonResult(range,second,22,22,summary,summary,0,java.math.BigDecimal.ZERO,emptyList())))
        compose.setContent { ExpenseAppTheme { AnalysisEvidenceCard(evidence) } }
        compose.onNodeWithText("A 条件：2026-10-01 至 2026-10-22").assertExists()
        compose.onNodeWithText("B 条件：2026-09-01 至 2026-09-22").assertExists()
        compose.onNodeWithText("关键词：first").assertExists()
        compose.onNodeWithText("关键词：second").assertExists()
    }
    @Test fun summaryShowsLocalExactAmountsAndHumanReadableScope() {
        val evidence=AnalysisEvidence("E1","summarize_expenses","snapshot","按分类汇总",EvidencePayload.Summary(meta,GroupBy.CATEGORY,
            SummaryResult(2,12345,listOf(SummaryGroup("food","餐饮",2,12345)))))
        compose.setContent { ExpenseAppTheme { AnalysisEvidenceCard(evidence) } }
        compose.onNodeWithText("合计 123.45 元").assertExists()
        compose.onNodeWithText("餐饮：123.45 元（2 笔）").assertExists()
        compose.onNodeWithText("2 笔 · 全部支出 · CNY",substring=true).assertExists()
        compose.onNodeWithText("快照 snapshot；统计完整").assertExists()
    }
    @Test fun trendMakesEveryLocalPointAvailableAsText() {
        val evidence=AnalysisEvidence("E2","trend_expenses","snapshot","逐日趋势",EvidencePayload.Trend(meta,TrendBucket.DAY,
            TrendResult(2,300,listOf(TrendPoint("2026-10-01",1,100),TrendPoint("2026-10-02",1,200)))))
        compose.setContent { ExpenseAppTheme { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { AnalysisEvidenceCard(evidence) } } }
        compose.onNodeWithText("查看逐点数据").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("2026-10-01：1.00 元（1 笔）").assertExists()
        compose.onNodeWithText("2026-10-02：2.00 元（1 笔）").assertExists()
    }
}
