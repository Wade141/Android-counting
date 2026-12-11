package com.example.monthlyexpense.analysis.session.api
import kotlinx.coroutines.CoroutineScope
interface AnalysisSessionLifecycle {
    fun activate(scope: CoroutineScope)
    fun onBackground()
    fun close()
}
