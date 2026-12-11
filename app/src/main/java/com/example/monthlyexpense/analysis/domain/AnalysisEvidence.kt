package com.example.monthlyexpense.analysis.domain

data class EvidenceMetadata(val snapshotId: String, val range: DateRange, val zoneId: String, val scope: ExpenseScope,
    val count: Int, val currency: String = "CNY", val complete: Boolean = true,
    val filters: List<AnalysisFilter> = emptyList())
data class ExpenseEvidenceRow(val date: String, val amountCents: Long, val categoryName: String, val name: String,
    val source: AnalysisSource, val merchant: String?, val note: String?)
sealed interface EvidencePayload {
    val metadata: EvidenceMetadata
    data class Context(override val metadata: EvidenceMetadata, val capturedAt: String, val categories: List<AnalysisCategory>,
        val sources: List<AnalysisSource>, val allowDetails: Boolean, val allowNotes: Boolean) : EvidencePayload
    data class Summary(override val metadata: EvidenceMetadata, val groupBy: GroupBy, val result: SummaryResult) : EvidencePayload
    data class Trend(override val metadata: EvidenceMetadata, val bucket: TrendBucket, val result: TrendResult) : EvidencePayload
    data class Comparison(override val metadata: EvidenceMetadata, val result: ComparisonResult) : EvidencePayload
    data class Budget(override val metadata: EvidenceMetadata, val result: BudgetResult) : EvidencePayload
    data class ExpensePage(override val metadata: EvidenceMetadata, val items: List<ExpenseEvidenceRow>,
        val totalCents: Long, val nextCursor: String?) : EvidencePayload
}
data class AnalysisEvidence(val id: String, val toolName: String, val snapshotId: String, val querySummary: String, val payload: EvidencePayload)
