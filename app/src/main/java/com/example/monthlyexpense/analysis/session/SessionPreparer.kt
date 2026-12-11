package com.example.monthlyexpense.analysis.session
import com.example.monthlyexpense.analysis.domain.DataGrant
import com.example.monthlyexpense.analysis.settings.api.SelectedAnalysisSettings
internal fun interface SessionPreparer {
    suspend fun prepare(settings: SelectedAnalysisSettings, grant: DataGrant): PreparedSession
}
