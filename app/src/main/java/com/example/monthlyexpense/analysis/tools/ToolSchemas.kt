package com.example.monthlyexpense.analysis.tools

import org.json.JSONArray
import org.json.JSONObject
import com.example.monthlyexpense.analysis.tools.api.ToolDefinition

/** Fixed protocol schema assembled from code; no model/user input becomes executable behavior. */
internal object ToolSchemas {
    private fun string() = JSONObject().put("type", "string")
    private fun enum(vararg values: String) = string().put("enum", JSONArray(values.toList()))
    private fun integer() = JSONObject().put("type", "integer").put("minimum", 0)
    private fun obj(properties: Map<String, JSONObject>, required: List<String> = emptyList()): JSONObject =
        JSONObject().put("type", "object").put("properties", JSONObject(properties)).put("additionalProperties", false).put("required", JSONArray(required))
    private fun array(items: JSONObject) = JSONObject().put("type", "array").put("items", items).put("maxItems", 100)
    private fun dates() = mapOf("startDate" to string(), "endDate" to string())
    private fun filter(includeDates: Boolean) = obj((if (includeDates) dates() else emptyMap()) + mapOf("keyword" to string().put("maxLength", 100), "categoryKeys" to array(string()),
        "sources" to array(enum("MANUAL", "WECHAT_AUTO", "ALIPAY_AUTO", "SCREENSHOT_OCR")),
        "minAmountCents" to integer(), "maxAmountCents" to integer()))
    fun definition(name: String, description: String, extra: Map<String, JSONObject> = emptyMap(), scoped: Boolean = true,
        required: List<String> = emptyList(), filterDates: Boolean = true): ToolDefinition {
        val common = if (scoped) mapOf("filter" to filter(filterDates), "scope" to enum("ALL", "REGULAR", "SPECIAL")) else emptyMap()
        return ToolDefinition(name, description, obj(common + extra, (if (scoped) listOf("scope") else emptyList()) + required).toString())
    }
    fun groupBy() = enum("NONE", "CATEGORY", "SOURCE", "MERCHANT")
    fun bucket() = enum("DAY", "MONTH")
    fun period() = obj(dates())
    fun month() = string().put("pattern", "^[0-9]{4}-[0-9]{2}$")
    fun cursor() = string()
    fun limit() = integer().put("minimum", 1).put("maximum", 50)
}
