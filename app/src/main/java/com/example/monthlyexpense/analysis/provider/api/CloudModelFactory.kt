package com.example.monthlyexpense.analysis.provider.api

import com.example.monthlyexpense.analysis.settings.api.ModelProfile
import com.example.monthlyexpense.analysis.tools.api.ToolDefinition

interface CloudModelFactory {
    fun open(profile: ModelProfile, systemPrompt: String, tools: List<ToolDefinition>): CloudModelSession
}
