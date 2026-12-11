package com.example.monthlyexpense.analysis.domain

import java.time.LocalDate

data class DateRange(val start: LocalDate, val endInclusive: LocalDate) {
    init { require(!endInclusive.isBefore(start)) { "Invalid date range" } }
}

data class DataGrant(val range: DateRange, val allowDetails: Boolean, val allowNotes: Boolean) {
    init { require(!allowNotes || allowDetails) { "Notes require detail access" } }
}

/** Per-session identity; epoch is a restore fence, not a durable transaction revision. */
data class SessionToken(val snapshotId: String, val bookGeneration: String, val epoch: Long)
