package com.example.monthlyexpense.analysis.provider

import org.json.JSONArray
import org.json.JSONObject

/** Project documented input-item shapes only, never the enclosing response or unknown output types. */
internal object ResponsesReplay {
    fun reasoning(item: JSONObject): JSONObject {
        val result = JSONObject().put("type", "reasoning").put("id", ProviderJson.string(item, "id"))
            .put("summary", textParts(ProviderJson.array(item, "summary"), "summary_text"))
        if (item.has("content")) result.put("content", textParts(ProviderJson.array(item, "content"), "reasoning_text"))
        ProviderJson.optionalString(item, "encrypted_content")?.let { result.put("encrypted_content", it) }
        status(item, result, required = false)
        return result
    }
    fun function(item: JSONObject): JSONObject {
        val arguments = ProviderJson.string(item, "arguments")
        val name = ProviderJson.string(item, "name")
        if (arguments.toByteArray(Charsets.UTF_8).size > 16384 || name.isBlank()) ProviderJson.invalid()
        val result = JSONObject().put("type", "function_call")
            .put("call_id", ProviderJson.string(item, "call_id")).put("name", name).put("arguments", arguments)
        ProviderJson.optionalString(item, "id")?.let { result.put("id", it) }
        status(item, result, required = false)
        return result
    }
    fun message(item: JSONObject): JSONObject {
        if (ProviderJson.string(item, "role") != "assistant") ProviderJson.invalid()
        val result = JSONObject().put("type", "message").put("id", ProviderJson.string(item, "id")).put("role", "assistant")
        status(item, result, required = true)
        ProviderJson.optionalString(item, "phase")?.let {
            if (it !in setOf("commentary", "final_answer")) ProviderJson.invalid()
            result.put("phase", it)
        }
        val content = ProviderJson.array(item, "content"); val copied = JSONArray()
        repeat(content.length()) {
            val part = content.getJSONObject(it)
            when (ProviderJson.string(part, "type")) {
                "output_text" -> {
                    val output = JSONObject().put("type", "output_text").put("text", ProviderJson.string(part, "text"))
                        .put("annotations", ProviderJson.array(part, "annotations"))
                    if (part.has("logprobs")) output.put("logprobs", ProviderJson.array(part, "logprobs"))
                    copied.put(output)
                }
                "refusal" -> copied.put(JSONObject().put("type", "refusal").put("refusal", ProviderJson.string(part, "refusal")))
                else -> ProviderJson.invalid()
            }
        }
        return result.put("content", copied)
    }
    private fun textParts(parts: JSONArray, type: String): JSONArray {
        val result = JSONArray()
        repeat(parts.length()) {
            val part = parts.getJSONObject(it)
            if (ProviderJson.string(part, "type") != type) ProviderJson.invalid()
            result.put(JSONObject().put("type", type).put("text", ProviderJson.string(part, "text")))
        }
        return result
    }
    private fun status(item: JSONObject, result: JSONObject, required: Boolean) {
        val status = ProviderJson.optionalString(item, "status")
        if (status == null && required || status != null && status != "completed") ProviderJson.invalid()
        if (status != null) result.put("status", status)
    }
}
