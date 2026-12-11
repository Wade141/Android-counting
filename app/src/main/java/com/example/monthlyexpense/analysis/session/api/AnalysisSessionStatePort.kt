package com.example.monthlyexpense.analysis.session.api
import kotlinx.coroutines.flow.StateFlow
interface AnalysisSessionStatePort { val state: StateFlow<AnalysisSessionState> }
