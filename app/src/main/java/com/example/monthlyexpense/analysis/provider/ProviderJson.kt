package com.example.monthlyexpense.analysis.provider

import android.util.JsonReader
import android.util.JsonToken
import com.example.monthlyexpense.analysis.provider.api.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.StringReader
import java.math.BigDecimal

/** Untrusted response parser, bounded before recursive descent. JSON framework types stay private. */
internal object ProviderJson {
    fun parse(text: String): JSONObject {
        if (text.toByteArray(Charsets.UTF_8).size > 1_048_576) throw ModelFailure(ModelErrorCode.RESPONSE_TOO_LARGE)
        validateStrings(text)
        return JsonReader(StringReader(text)).use { reader ->
            reader.isLenient = false
            val value = read(reader, 0) as? JSONObject ?: invalid()
            if (reader.peek() != JsonToken.END_DOCUMENT) invalid()
            value
        }
    }
    fun string(json: JSONObject, name: String): String = json.opt(name) as? String ?: invalid()
    fun optionalString(json: JSONObject, name: String): String? =
        if (!json.has(name) || json.isNull(name)) null else string(json, name)
    fun array(json: JSONObject, name: String): JSONArray = json.opt(name) as? JSONArray ?: invalid()
    fun obj(json: JSONObject, name: String): JSONObject = json.opt(name) as? JSONObject ?: invalid()
    fun usage(json: JSONObject, input: String, output: String): TokenUsage? {
        if (!json.has("usage") || json.isNull("usage")) return null
        val usage = obj(json, "usage")
        fun count(name: String): Long? {
            if (!usage.has(name) || usage.isNull(name)) return null
            val number = usage.opt(name) as? Number ?: invalid()
            return BigDecimal(number.toString()).longValueExact().also { if (it < 0) invalid() }
        }
        return TokenUsage(count(input), count(output), count("total_tokens"))
    }
    private fun read(reader: JsonReader, depth: Int): Any {
        if (depth > 32) invalid()
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                val value = JSONObject(); val names = HashSet<String>()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    if (!names.add(name)) invalid()
                    value.put(name, read(reader, depth + 1))
                }
                reader.endObject(); value
            }
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray(); val value = JSONArray()
                while (reader.hasNext()) value.put(read(reader, depth + 1))
                reader.endArray(); value
            }
            JsonToken.STRING -> reader.nextString()
            JsonToken.NUMBER -> BigDecimal(reader.nextString())
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> { reader.nextNull(); JSONObject.NULL }
            else -> invalid()
        }
    }
    // JsonReader on Android permits bad escapes/control characters despite isLenient=false.
    private fun validateStrings(text: String) {
        var quoted = false; var index = 0
        while (index < text.length) {
            val char = text[index++]
            if (char == '"') { quoted = !quoted; continue }
            if (!quoted) continue
            if (char.code < 32) invalid()
            if (char != '\\') continue
            if (index == text.length) invalid()
            when (text[index++]) {
                '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> Unit
                'u' -> repeat(4) { if (index == text.length || text[index++] !in "0123456789abcdefABCDEF") invalid() }
                else -> invalid()
            }
        }
        if (quoted) invalid()
    }
    fun invalid(): Nothing = throw ModelFailure(ModelErrorCode.PROTOCOL)
}
