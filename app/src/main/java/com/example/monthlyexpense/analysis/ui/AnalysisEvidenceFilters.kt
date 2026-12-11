package com.example.monthlyexpense.analysis.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.example.monthlyexpense.analysis.domain.AnalysisFilter
import com.example.monthlyexpense.analysis.domain.AnalysisSource
import com.example.monthlyexpense.analysis.domain.EvidenceMetadata
import java.math.BigDecimal

/** Render the exact local query restrictions, including separate A/B comparison inputs. */
@Composable
internal fun AnalysisEvidenceFilters(metadata:EvidenceMetadata,comparison:Boolean) {
    Text("仅代表以下筛选条件的结果；全部支出指包含常规和特殊支出，不代表未筛选。")
    metadata.filters.ifEmpty { listOf(AnalysisFilter(metadata.range)) }.forEachIndexed { index,filter ->
        val label=if(comparison) if(index==0) "A 条件" else "B 条件" else "筛选条件"
        Text("$label：${filter.range.start} 至 ${filter.range.endInclusive}")
        Text("关键词：${filter.keyword.ifEmpty { "不限" }}")
        Text("分类标识：${filter.categoryKeys.sorted().joinToString().ifEmpty { "不限" }}")
        Text("来源：${filter.sources.sortedBy { it.name }.joinToString { when(it) {
            AnalysisSource.MANUAL->"手动记账"; AnalysisSource.WECHAT_AUTO->"微信自动记账"
            AnalysisSource.ALIPAY_AUTO->"支付宝自动记账"; AnalysisSource.SCREENSHOT_OCR->"截图记账"
        } }.ifEmpty { "不限" }}")
        val lower=filter.minAmountCents?.let { "至少 ${BigDecimal.valueOf(it,2).toPlainString()} 元" } ?: "下限不限"
        val upper=filter.maxAmountCents?.let { "至多 ${BigDecimal.valueOf(it,2).toPlainString()} 元" } ?: "上限不限"
        Text("单笔金额：$lower；$upper")
    }
}
