package com.example.monthlyexpense.analysis.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.example.monthlyexpense.analysis.domain.*
import java.math.BigDecimal

private fun money(cents:Long)=BigDecimal.valueOf(cents,2).toPlainString()+" 元"
@Composable
internal fun AnalysisEvidenceCard(evidence:AnalysisEvidence) {
    val payload=evidence.payload; val meta=payload.metadata
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text("[${evidence.id}] 本地核对事实",style=MaterialTheme.typography.titleMedium)
        Text(evidence.querySummary)
        val scope=when(meta.scope) { ExpenseScope.ALL->"全部支出"; ExpenseScope.REGULAR->"常规支出"; ExpenseScope.SPECIAL->"特殊支出" }
        val count=if(payload is EvidencePayload.Comparison) "A ${payload.result.summaryA.count} 笔 / B ${payload.result.summaryB.count} 笔" else "${meta.count} 笔"
        Text("${meta.range.start} 至 ${meta.range.endInclusive} · ${meta.zoneId} · $count · $scope · ${meta.currency}")
        Text("快照 ${meta.snapshotId}；${if(meta.complete) "统计完整" else "统计不完整"}",style=MaterialTheme.typography.labelSmall)
        AnalysisEvidenceFilters(meta,payload is EvidencePayload.Comparison)
        when(payload) {
            is EvidencePayload.Context -> Text("快照生成：${payload.capturedAt}\n可用分类：${payload.categories.joinToString { it.name }}")
            is EvidencePayload.Summary -> {
                Text("合计 ${money(payload.result.totalCents)}")
                EvidenceChart(payload.result.groups.map { it.totalCents },false)
                payload.result.groups.forEach { Text("${it.label}：${money(it.totalCents)}（${it.count} 笔）") }
            }
            is EvidencePayload.Trend -> {
                Text("合计 ${money(payload.result.totalCents)}；${payload.result.points.size} 个时间点")
                EvidenceChart(payload.result.points.map { it.totalCents },true)
                var expanded by remember(evidence.id) { mutableStateOf(false) }
                TextButton(onClick={expanded=!expanded}) { Text(if(expanded) "收起逐点数据" else "查看逐点数据") }
                if(expanded) payload.result.points.forEach { Text("${it.period}：${money(it.totalCents)}（${it.count} 笔）") }
            }
            is EvidencePayload.Comparison -> {
                val r=payload.result
                Text("A ${r.periodA.start} 至 ${r.periodA.endInclusive}：${money(r.summaryA.totalCents)}")
                Text("B ${r.periodB.start} 至 ${r.periodB.endInclusive}：${money(r.summaryB.totalCents)}")
                Text("差额 ${money(r.deltaCents)}；${r.deltaPercent?.let { "$it%" } ?: "基期为零，百分比未定义"}")
                r.categories.forEach { Text("${it.label}：差额 ${money(it.deltaCents)}") }
            }
            is EvidencePayload.Budget -> {
                val r=payload.result
                Text("${r.month} 预算：${r.budgetCents?.let(::money) ?: "未设置"}（${when(r.origin) { BudgetOrigin.STORED->"已保存"; BudgetOrigin.INHERITED_REFERENCE->"继承参考，非历史设置"; BudgetOrigin.NONE->"无预算" }}）")
                Text("常规 ${money(r.regularTotalCents)} / 特殊 ${money(r.specialTotalCents)} / 总支出 ${money(r.allTotalCents)}")
                Text("剩余 ${r.remainingCents?.let(::money) ?: "未提供"}")
                r.currentDay?.let { Text("今日常规 ${money(it.regularSpentCents)} / 当前日预算 ${money(it.budgetCents)}") }
            }
            is EvidencePayload.ExpensePage -> {
                Text("匹配总额 ${money(payload.totalCents)}；本页 ${payload.items.size} 笔")
                payload.items.forEach { Text("${it.date} ${it.name} ${money(it.amountCents)} · ${it.categoryName}\n${it.merchant.orEmpty()} ${it.note.orEmpty()}") }
                if(payload.nextCursor!=null) Text("还有明细，可继续提问查询下一页。")
            }
        }
    } }
}
@Composable
private fun EvidenceChart(values:List<Long>,line:Boolean) {
    if(values.isEmpty()) return
    val color=MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(100.dp)) {
        val max=values.maxOrNull()!!.coerceAtLeast(1).toDouble()
        val width=size.width/values.size
        val points=values.mapIndexed { index,value -> Offset(width*(index+0.5f),size.height*(1-(value/max).toFloat())) }
        if(line) {
            points.zipWithNext().forEach { (a,b)->drawLine(color,a,b,3.dp.toPx()) }
            points.forEach { drawCircle(color,2.dp.toPx(),it) }
        } else points.forEach { point -> drawLine(color,Offset(point.x,size.height),point,width.coerceAtMost(28.dp.toPx())*0.8f) }
    }
}
