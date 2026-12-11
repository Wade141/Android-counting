package com.example.monthlyexpense.analysis.tools

import com.example.monthlyexpense.analysis.domain.AnalysisSnapshot
import com.example.monthlyexpense.analysis.engine.api.AnalysisQueryFactory
import com.example.monthlyexpense.analysis.tools.api.*
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal class DefaultToolSessionFactory(private val queries: AnalysisQueryFactory,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val registry: AnalysisToolRegistry = AnalysisToolRegistry.standard()) : ToolSessionFactory {
    override fun bind(snapshot: AnalysisSnapshot): ToolSession = BoundToolSession(snapshot, queries, registry, dispatcher)
}
