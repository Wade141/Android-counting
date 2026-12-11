package com.example.monthlyexpense.analysis.data.api

import com.example.monthlyexpense.analysis.domain.AnalysisSnapshot
import com.example.monthlyexpense.analysis.domain.DataGrant
import java.time.LocalDate
import java.time.ZoneId

interface SnapshotReader {
    suspend fun capture(grant: DataGrant, today: LocalDate, zoneId: ZoneId): AnalysisSnapshot
}

enum class AnalysisReadError { RESTORING, SNAPSHOT_TOO_LARGE, DATABASE_ERROR }

/** Intentionally excludes the cause: SQL, file paths and ledger text must not escape this port. */
class AnalysisReadException(val code: AnalysisReadError) : RuntimeException(code.name)
