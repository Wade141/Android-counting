package com.example.monthlyexpense.analysis.tools.api

import com.example.monthlyexpense.analysis.domain.AnalysisSnapshot

interface ToolSessionFactory { fun bind(snapshot: AnalysisSnapshot): ToolSession }
