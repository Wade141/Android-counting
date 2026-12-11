package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.domain.*
import com.example.monthlyexpense.analysis.session.api.*
import com.example.monthlyexpense.analysis.settings.api.ModelProfile
import java.time.LocalDate

internal data class GrantDraft(val start:String,val end:String,val allowDetails:Boolean=false,val allowNotes:Boolean=false) {
    fun grant(today:LocalDate):DataGrant? = try {
        val from=LocalDate.parse(start); val to=LocalDate.parse(end)
        if(from>to || to>today) null else DataGrant(DateRange(from,to),allowDetails,allowDetails && allowNotes)
    } catch(_:IllegalArgumentException) { null } catch(_:java.time.DateTimeException) { null }
}
internal data class AnalysisUiState(
    val session:AnalysisSessionState=AnalysisSessionState(),val grant:GrantDraft,
    val profile:ModelProfile?=null,val hasKey:Boolean=false,val enabled:Boolean=false,
    val consent:Boolean=false,val authorized:Boolean=false,val preparing:Boolean=false,val message:String?=null
) {
    val configured get()=profile!=null && hasKey && enabled
    val busy get()=preparing || session.status in setOf(AnalysisSessionStatus.PreparingSnapshot,AnalysisSessionStatus.RequestingModel,AnalysisSessionStatus.ExecutingTools)
    val canSend get()=configured && consent && authorized && !busy && session.sessionInfo!=null &&
        session.status in setOf(AnalysisSessionStatus.Idle,AnalysisSessionStatus.Completed)
}
