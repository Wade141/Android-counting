package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.settings.api.ModelProfile
import com.example.monthlyexpense.analysis.tools.api.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

internal class AnthropicMessagesCodec : ProtocolCodec {
    override val suffix = "/messages"

    override fun inputItems(inputs: List<ModelInput>): List<JSONObject> {
        if (inputs.singleOrNull() is ModelInput.User) {
            return listOf(JSONObject().put("role", "user").put("content", (inputs.single() as ModelInput.User).text))
        }
        val results = JSONArray()
        inputs.forEach {
            if (it !is ModelInput.ToolOutput) ProviderJson.invalid()
            results.put(JSONObject().put("type", "tool_result").put("tool_use_id", it.callId)
                .put("content", it.contentJson).put("is_error", it.isError))
        }
        return listOf(JSONObject().put("role", "user").put("content", results))
    }

    override fun request(profile: ModelProfile, prompt: String, tools: List<ToolDefinition>, items: List<JSONObject>): String {
        val definitions = JSONArray()
        tools.forEach { definitions.put(JSONObject().put("name", it.name).put("description", it.description)
            .put("input_schema", ProviderJson.parse(it.parametersJson))) }
        return JSONObject().put("model", profile.modelId).put("system", prompt).put("messages", JSONArray(items))
            .put("tools", definitions).put("max_tokens", 4096).put("stream", false).toString()
    }

    override fun decode(body: String): DecodedModelTurn {
        val json = ProviderJson.parse(body)
        if (ProviderJson.string(json, "type") != "message" || ProviderJson.string(json, "role") != "assistant") ProviderJson.invalid()
        val usage = ProviderJson.usage(json, "input_tokens", "output_tokens")
        val content = ProviderJson.array(json, "content")
        val text = StringBuilder()
        val calls = mutableListOf<ToolCall>()
        repeat(content.length()) { index ->
            val block = content.getJSONObject(index)
            when (ProviderJson.string(block, "type")) {
                "text" -> text.append(ProviderJson.string(block, "text"))
                "tool_use" -> {
                    val name = ProviderJson.string(block, "name")
                    val arguments = ProviderJson.obj(block, "input").toString()
                    if (name.isBlank() || arguments.toByteArray(Charsets.UTF_8).size > 16384 || calls.size >= 12) ProviderJson.invalid()
                    calls += ToolCall(ProviderJson.string(block, "id"), name, arguments)
                }
                // Thinking and server-side tools require separate replay semantics; never silently discard them.
                else -> ProviderJson.invalid()
            }
        }
        val finish = when (ProviderJson.string(json, "stop_reason")) {
            "end_turn" -> { if (calls.isNotEmpty() || text.isBlank()) ProviderJson.invalid(); ModelFinish.COMPLETE }
            "tool_use" -> { if (calls.isEmpty()) ProviderJson.invalid(); ModelFinish.TOOL_CALLS }
            "max_tokens" -> ModelFinish.TRUNCATED
            "refusal" -> ModelFinish.REFUSED
            else -> ProviderJson.invalid()
        }
        val terminal = finish == ModelFinish.TRUNCATED || finish == ModelFinish.REFUSED
        return DecodedModelTurn(ModelTurn(text.toString().takeIf { it.isNotBlank() },
            if (terminal) emptyList() else Collections.unmodifiableList(calls), usage, finish),
            if (terminal) emptyList() else listOf(JSONObject().put("role", "assistant").put("content", content)))
    }
}
