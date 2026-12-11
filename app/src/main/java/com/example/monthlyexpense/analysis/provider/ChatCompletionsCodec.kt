package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.tools.api.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

internal class ChatCompletionsCodec : ProtocolCodec {
    override val suffix = "/chat/completions"
    override fun inputItems(inputs: List<ModelInput>) = inputs.map {
        when (it) {
            is ModelInput.User -> JSONObject().put("role", "user").put("content", it.text)
            is ModelInput.ToolOutput -> JSONObject().put("role", "tool").put("tool_call_id", it.callId).put("content", it.contentJson)
        }
    }
    override fun request(profile: ModelProfile, prompt: String, tools: List<ToolDefinition>, items: List<JSONObject>): String {
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", prompt))
        items.forEach(messages::put)
        val definitions = JSONArray()
        tools.forEach { definitions.put(JSONObject().put("type", "function").put("function",
            JSONObject().put("name", it.name).put("description", it.description).put("parameters", ProviderJson.parse(it.parametersJson)))) }
        return JSONObject().put("model", profile.modelId).put("messages", messages).put("tools", definitions)
            .put("max_tokens", 4096).put("stream", false).toString()
    }
    override fun decode(body: String): DecodedModelTurn {
        val json = ProviderJson.parse(body)
        val usage = ProviderJson.usage(json, "prompt_tokens", "completion_tokens")
        val choices = ProviderJson.array(json, "choices")
        if (choices.length() != 1) ProviderJson.invalid()
        val choice = choices.getJSONObject(0)
        val finish = ProviderJson.string(choice, "finish_reason")
        val message = ProviderJson.obj(choice, "message")
        if (ProviderJson.string(message, "role") != "assistant") ProviderJson.invalid()
        val content = ProviderJson.optionalString(message, "content")
        if (finish == "length") return DecodedModelTurn(ModelTurn(content, emptyList(), usage, ModelFinish.TRUNCATED), emptyList())
        if (finish == "content_filter" || ProviderJson.optionalString(message, "refusal") != null)
            return DecodedModelTurn(ModelTurn(content, emptyList(), usage, ModelFinish.REFUSED), emptyList())
        if (finish !in setOf("stop", "tool_calls")) ProviderJson.invalid()
        val replay = JSONObject().put("role", "assistant").put("content", content ?: JSONObject.NULL)
        // Preserve private reasoning on ALL tool-enabled turns, including final answers.
        ProviderJson.optionalString(message, "reasoning_content")?.let { replay.put("reasoning_content", it) }
        val calls = mutableListOf<ToolCall>()
        if (message.has("tool_calls") && !message.isNull("tool_calls")) {
            val items = ProviderJson.array(message, "tool_calls"); val copied = JSONArray()
            if (items.length() > 12) ProviderJson.invalid()
            repeat(items.length()) {
                val call = items.getJSONObject(it)
                if (ProviderJson.string(call, "type") != "function") ProviderJson.invalid()
                val function = ProviderJson.obj(call, "function")
                val id = ProviderJson.string(call, "id"); val name = ProviderJson.string(function, "name")
                val arguments = ProviderJson.string(function, "arguments")
                if (name.isBlank() || arguments.toByteArray(Charsets.UTF_8).size > 16384) ProviderJson.invalid()
                calls += ToolCall(id, name, arguments)
                copied.put(JSONObject().put("id", id).put("type", "function")
                    .put("function", JSONObject().put("name", name).put("arguments", arguments)))
            }
            replay.put("tool_calls", copied)
        }
        if (finish == "tool_calls" && calls.isEmpty() || calls.isEmpty() && content.isNullOrBlank()) ProviderJson.invalid()
        val result = ModelTurn(content?.takeIf { it.isNotBlank() }, Collections.unmodifiableList(calls), usage,
            if (calls.isEmpty()) ModelFinish.COMPLETE else ModelFinish.TOOL_CALLS)
        return DecodedModelTurn(result, listOf(replay))
    }
}
