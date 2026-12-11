package com.example.monthlyexpense.analysis.session

import com.example.monthlyexpense.analysis.data.api.SnapshotReader
import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.tools.api.*
import com.example.monthlyexpense.analysis.prompt.api.PromptComposer
import com.example.monthlyexpense.analysis.session.api.SessionDisplayInfo
import com.example.monthlyexpense.analysis.settings.api.SelectedAnalysisSettings
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Clock
import java.time.LocalDate

internal class DefaultSessionPreparer(private val snapshots: SnapshotReader, private val models: CloudModelFactory,
    private val toolFactory: ToolSessionFactory, private val prompts: PromptComposer, private val clock: Clock) : SessionPreparer {
    override suspend fun prepare(settings: SelectedAnalysisSettings, grant: DataGrant): PreparedSession {
        val today=LocalDate.now(clock)
        require(!grant.range.endInclusive.isAfter(today))
        val snapshot=snapshots.capture(grant,today,clock.zone)
        var tools: ToolSession?=null; var model: CloudModelSession?=null
        try {
            currentCoroutineContext().ensureActive()
            val prompt=prompts.build(SessionPromptContext(snapshot.today,snapshot.zoneId,snapshot.grant.range,"CNY",
                snapshot.grant.allowDetails,snapshot.grant.allowNotes),settings.userPrompt)
            tools=toolFactory.bind(snapshot)
            currentCoroutineContext().ensureActive()
            model=models.open(settings.profile,prompt,tools.definitions)
            currentCoroutineContext().ensureActive()
            return PreparedSession(snapshot.token,SessionDisplayInfo(snapshot.token.snapshotId,snapshot.createdAt,grant.range,
                settings.profile.displayName + " / " + settings.profile.modelId, settings.profile.origin),model,tools)
        } catch(error: Throwable) {
            releaseSessions(model,tools)
            throw error
        }
    }
}
