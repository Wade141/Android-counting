package com.example.monthlyexpense.analysis.tools

import com.example.monthlyexpense.analysis.domain.*
import java.time.LocalDate
import java.time.YearMonth

internal class ToolArguments(private val fields: Map<String, JsonValue>) {
    fun identity(): String = canonical(JsonValue.Object(fields))
    private fun canonical(value: JsonValue): String = when(value) {
        is JsonValue.Object -> "o" + value.value.toSortedMap().entries.joinToString("") { "${it.key.length}:${it.key}${canonical(it.value)}" } + ";"
        is JsonValue.Array -> "a" + value.value.joinToString("") { canonical(it) } + ";"
        is JsonValue.Text -> "s${value.value.length}:${value.value}"
        is JsonValue.Number -> "n${value.value.length}:${value.value}"
        is JsonValue.Boolean -> if(value.value) "t" else "f"
        JsonValue.Null -> "z"
    }
    fun only(vararg names: String) { if (fields.keys.any { it !in names }) invalid() }
    fun has(name: String): Boolean = name in fields
    fun string(name: String, default: String? = null): String = if (!has(name)) default ?: invalid()
        else (fields[name] as? JsonValue.Text)?.value ?: invalid()
    fun objectValue(name: String): ToolArguments = if (!has(name)) ToolArguments(emptyMap())
        else ToolArguments((fields[name] as? JsonValue.Object)?.value ?: invalid())
    fun strings(name: String): Set<String> = if (!has(name)) emptySet() else {
        val values = (fields[name] as? JsonValue.Array)?.value ?: invalid()
        if (values.size > 100) invalid()
        values.map { (it as? JsonValue.Text)?.value ?: invalid() }.toSet()
    }
    fun amount(name: String): Long? {
        if (!has(name)) return null
        val number = (fields[name] as? JsonValue.Number)?.value ?: invalid()
        if (!number.matches(Regex("0|[1-9][0-9]*"))) invalid()
        return number.toLongOrNull() ?: invalid()
    }
    fun limit(): Int = (amount("limit") ?: 50).let { if (it !in 1..50) invalid(); it.toInt() }
    inline fun <reified T : Enum<T>> enum(name: String, default: T? = null): T {
        val value = string(name, default?.name)
        return enumValues<T>().find { it.name == value } ?: throw ToolFailure(ToolError.INVALID_ARGUMENT)
    }
    fun date(name: String, default: LocalDate? = null): LocalDate = parseDate(string(name, default?.toString()))
    fun month(name: String): YearMonth = try {
        val value = string(name)
        if (!value.matches(Regex("[0-9]{4}-[0-9]{2}"))) invalid()
        YearMonth.parse(value)
    } catch (_: java.time.DateTimeException) { invalid() }

    fun filter(grant: DataGrant, rangeOverride: DateRange? = null): AnalysisFilter {
        only("startDate", "endDate", "keyword", "categoryKeys", "sources", "minAmountCents", "maxAmountCents")
        if (rangeOverride != null && (has("startDate") || has("endDate"))) invalid()
        val range = rangeOverride ?: range(date("startDate", grant.range.start), date("endDate", grant.range.endInclusive))
        if (range.start < grant.range.start || range.endInclusive > grant.range.endInclusive) throw ToolFailure(ToolError.OUT_OF_SCOPE)
        val keyword = string("keyword", "")
        if (keyword.codePointCount(0, keyword.length) > 100) invalid()
        val min = amount("minAmountCents"); val max = amount("maxAmountCents")
        if (min != null && max != null && min > max) invalid()
        val sources = strings("sources").map { name -> AnalysisSource.entries.find { it.name == name } ?: invalid() }.toSet()
        return AnalysisFilter(range, keyword, strings("categoryKeys"), sources, min, max)
    }
    fun period(default: DateRange): DateRange {
        only("startDate", "endDate")
        return range(date("startDate", default.start), date("endDate", default.endInclusive))
    }
    private fun range(start: LocalDate, end: LocalDate): DateRange {
        if (end < start) invalid()
        return DateRange(start, end)
    }
    private fun parseDate(value: String): LocalDate = try {
        if (!value.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) invalid()
        LocalDate.parse(value)
    } catch (_: java.time.DateTimeException) { invalid() }
    private fun invalid(): Nothing = throw ToolFailure(ToolError.INVALID_ARGUMENT)
}
