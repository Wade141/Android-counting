package com.example.monthlyexpense.analysis.tools

import android.util.JsonReader
import android.util.JsonToken
import java.io.StringReader

internal enum class ToolError { INVALID_ARGUMENT, PERMISSION_DENIED, OUT_OF_SCOPE, INVALID_CURSOR, LIMIT_EXCEEDED,
    RANGE_INCOMPLETE, AMOUNT_OVERFLOW, UNKNOWN_TOOL, INTERNAL_ERROR }
internal fun ToolError.status() = when(this) {
    ToolError.INVALID_ARGUMENT, ToolError.OUT_OF_SCOPE, ToolError.INVALID_CURSOR, ToolError.RANGE_INCOMPLETE -> com.example.monthlyexpense.analysis.tools.api.ToolResultStatus.CORRECTABLE_ERROR
    ToolError.PERMISSION_DENIED, ToolError.UNKNOWN_TOOL -> com.example.monthlyexpense.analysis.tools.api.ToolResultStatus.REJECTED
    ToolError.LIMIT_EXCEEDED -> com.example.monthlyexpense.analysis.tools.api.ToolResultStatus.LIMIT_REACHED
    else -> com.example.monthlyexpense.analysis.tools.api.ToolResultStatus.FAILED
}
internal class ToolFailure(val code: ToolError) : RuntimeException(code.name)
internal sealed interface JsonValue {
    data class Text(val value: String) : JsonValue
    data class Number(val value: String) : JsonValue
    data class Object(val value: Map<String, JsonValue>) : JsonValue
    data class Array(val value: List<JsonValue>) : JsonValue
    data class Boolean(val value: kotlin.Boolean) : JsonValue
    data object Null : JsonValue
}

internal object AnalysisToolJson {
    fun parse(json: String): ToolArguments {
        if (json.toByteArray(Charsets.UTF_8).size > 16 * 1024) throw ToolFailure(ToolError.LIMIT_EXCEEDED)
        validateStrings(json)
        try {
            return JsonReader(StringReader(json)).use { reader ->
                reader.isLenient = false
                val root = read(reader, 0) as? JsonValue.Object ?: invalid()
                if (reader.peek() != JsonToken.END_DOCUMENT) invalid()
                ToolArguments(root.value)
            }
        } catch (error: ToolFailure) { throw error }
        catch (_: Exception) { invalid() }
    }
    // Android JsonReader accepts unknown escapes and raw controls even with leniency disabled.
    // Validate string lexemes first; structural parsing and duplicate detection remain in JsonReader.
    private fun validateStrings(json: String) {
        var quoted = false
        var index = 0
        while (index < json.length) {
            val char = json[index++]
            if (char == '"') { quoted = !quoted; continue }
            if (!quoted) continue
            if (char.code < 0x20) invalid()
            if (char != '\\') continue
            if (index == json.length) invalid()
            when (json[index++]) {
                '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> Unit
                'u' -> repeat(4) {
                    if (index == json.length || json[index++] !in "0123456789abcdefABCDEF") invalid()
                }
                else -> invalid()
            }
        }
        if (quoted) invalid()
    }
    private fun read(reader: JsonReader, depth: Int): JsonValue {
        if (depth > 8) invalid()
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                val result = linkedMapOf<String, JsonValue>()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    if (name in result) invalid()
                    result[name] = read(reader, depth + 1)
                }
                reader.endObject(); JsonValue.Object(result)
            }
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray(); val result = mutableListOf<JsonValue>()
                while (reader.hasNext()) result += read(reader, depth + 1)
                reader.endArray(); JsonValue.Array(result)
            }
            JsonToken.STRING -> JsonValue.Text(reader.nextString())
            JsonToken.NUMBER -> JsonValue.Number(reader.nextString())
            JsonToken.BOOLEAN -> JsonValue.Boolean(reader.nextBoolean())
            JsonToken.NULL -> { reader.nextNull(); JsonValue.Null }
            else -> invalid()
        }
    }
    private fun invalid(): Nothing = throw ToolFailure(ToolError.INVALID_ARGUMENT)
}
