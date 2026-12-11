package com.example.monthlyexpense.analysis.domain

import java.time.LocalDate
import java.time.ZoneId

data class SessionPromptContext(
    val today: LocalDate, val zoneId: ZoneId, val range: DateRange, val currency: String,
    val allowDetails: Boolean, val allowNotes: Boolean
) {
    init { require(!allowNotes || allowDetails); require(currency == "CNY") }
}
