package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.api.CloudModelSession
import com.example.monthlyexpense.analysis.provider.spi.ModelTransport
import com.example.monthlyexpense.analysis.settings.api.ModelProfile
import com.example.monthlyexpense.analysis.tools.api.ToolDefinition

internal class AnthropicMessagesSession(
    profile: ModelProfile, systemPrompt: String, tools: List<ToolDefinition>, transport: ModelTransport
) : CloudModelSession by ProtocolSession(profile, systemPrompt, tools, transport, AnthropicMessagesCodec())
