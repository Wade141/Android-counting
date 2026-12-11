package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.settings.api.ModelProfile
import com.example.monthlyexpense.analysis.tools.api.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

internal class ResponsesCodec : ProtocolCodec {
    override val suffix = "/responses"
    override fun inputItems(inputs: List<ModelInput>) = inputs.map {
        when (it) {
            is ModelInput.User -> JSONObject().put("role", "user").put("content", it.text)
            is ModelInput.ToolOutput -> JSONObject().put("type", "function_call_output")
                .put("call_id", it.callId).put("output", it.contentJson)
        }
    }
    override fun request(profile: ModelProfile, prompt: String, tools: List<ToolDefinition>, items: List<JSONObject>): String {
        val definitions = JSONArray()
        tools.forEach { definitions.put(JSONObject().put("type", "function").put("name", it.name)
            .put("description", it.description).put("parameters", ProviderJson.parse(it.parametersJson)).put("strict", false)) }
        return JSONObject().put("model", profile.modelId).put("instructions", prompt).put("input", JSONArray(items))
            .put("tools", definitions).put("max_output_tokens", 4096).put("store", false).put("stream", false)
            .put("include", JSONArray().put("reasoning.encrypted_content")).toString()
    }
    override fun decode(body: String): DecodedModelTurn {
        val json = ProviderJson.parse(body)
        val usage = ProviderJson.usage(json, "input_tokens", "output_tokens")
        when (ProviderJson.string(json, "status")) {
            "completed" -> Unit
            "incomplete" -> {
                val reason = ProviderJson.string(ProviderJson.obj(json, "incomplete_details"), "reason")
                val finish = when (reason) {
                    "max_output_tokens" -> ModelFinish.TRUNCATED
                    "content_filter" -> ModelFinish.REFUSED
                    else -> ProviderJson.invalid()
                }
                return DecodedModelTurn(ModelTurn(null, emptyList(), usage, finish), emptyList())
            }
            "failed" -> throw ModelFailure(ModelErrorCode.SERVER_ERROR)
            else -> ProviderJson.invalid()
        }
        val output = ProviderJson.array(json, "output")
        val replay = mutableListOf<JSONObject>(); val calls = mutableListOf<ToolCall>(); val text = mutableListOf<String>()
        var refused = false
        repeat(output.length()) {
            val item = output.getJSONObject(it)
            when (ProviderJson.string(item, "type")) {
                "reasoning" -> replay += ResponsesReplay.reasoning(item)
                "function_call" -> {
                    val copied = ResponsesReplay.function(item)
                    calls += ToolCall(copied.getString("call_id"), copied.getString("name"), copied.getString("arguments"))
                    replay += copied
                }
                "message" -> {
                    val copied = ResponsesReplay.message(item)
                    val content = copied.getJSONArray("content")
                    repeat(content.length()) { index ->
                        val part = content.getJSONObject(index)
                        if (part.getString("type") == "refusal") refused = true
                        else text += part.getString("text")
                    }
                    replay += copied
                }
                else -> ProviderJson.invalid()
            }
        }
        if (calls.size > 12 || !refused && calls.isEmpty() && text.all { it.isBlank() }) ProviderJson.invalid()
        val finish = when { refused -> ModelFinish.REFUSED; calls.isNotEmpty() -> ModelFinish.TOOL_CALLS; else -> ModelFinish.COMPLETE }
        val turn = ModelTurn(text.joinToString("\n").takeIf { it.isNotBlank() },
            if (refused) emptyList() else Collections.unmodifiableList(calls), usage, finish)
        return DecodedModelTurn(turn, replay)
    }
}
