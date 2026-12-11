package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.settings.api.ModelProfile
import com.example.monthlyexpense.analysis.tools.api.ToolDefinition
import org.json.JSONObject

internal data class DecodedModelTurn(val turn: ModelTurn, val replay: List<JSONObject>)
internal interface ProtocolCodec {
    val suffix: String
    fun inputItems(inputs: List<ModelInput>): List<JSONObject>
    fun request(profile: ModelProfile, prompt: String, tools: List<ToolDefinition>, items: List<JSONObject>): String
    fun decode(body: String): DecodedModelTurn
}
