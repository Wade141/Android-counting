package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.provider.spi.ModelTransport
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.tools.api.ToolDefinition
import org.json.JSONObject

internal fun modelProfile(protocol: ApiProtocol = ApiProtocol.RESPONSES, root: String = "https://example.test/v1") =
    ModelProfile("profile", "Synthetic", protocol, root, "synthetic-model", 1)
internal val echoTool = ToolDefinition("analysis_echo", "Echo a synthetic value",
    """{"type":"object","properties":{"value":{"type":"string"}},"required":["value"],"additionalProperties":false}""")
internal fun chatText(text: String = "done") = """{"choices":[{"message":{"role":"assistant","content":${JSONObject.quote(text)}},"finish_reason":"stop"}]}"""
internal fun responsesText(text: String = "done") = """{"status":"completed","output":[{"id":"msg1","type":"message","role":"assistant","status":"completed","content":[{"type":"output_text","text":${JSONObject.quote(text)},"annotations":[]}]}]}"""
internal class FakeModelTransport(var handler: suspend (String) -> String) : ModelTransport {
    val bodies = mutableListOf<String>()
    val profiles = mutableListOf<ModelProfile>()
    val suffixes = mutableListOf<String>()
    override suspend fun post(profile: ModelProfile, suffix: String, bodyJson: String): String {
        profiles += profile; suffixes += suffix; bodies += bodyJson
        return handler(bodyJson)
    }
}
