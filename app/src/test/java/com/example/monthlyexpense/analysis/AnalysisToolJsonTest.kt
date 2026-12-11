package com.example.monthlyexpense.analysis

import android.app.Application
import com.example.monthlyexpense.analysis.tools.AnalysisToolJson
import com.example.monthlyexpense.analysis.tools.ToolFailure
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AnalysisToolJsonTest {
    @Test fun parser_rejectsDuplicateKeysTrailingContentWrongRootAndLargeInput() {
        listOf("{\"scope\":\"ALL\",\"scope\":\"SPECIAL\"}", "{} {}", "[]", "{\"filter\":{\"keyword\":\"a\",\"keyword\":\"b\"}}",
            "{\"x\":\"${"密".repeat(6000)}\"}", "{\"x\":NaN}", "{x:1}").forEach {
            assertThrows(it.take(60), ToolFailure::class.java) { AnalysisToolJson.parse(it) }
        }
    }
    @Test fun parser_preservesLiteralTextAndRejectsUnknownFields() {
        val args = AnalysisToolJson.parse("{\"keyword\":\"%_ DROP TABLE expenses;\"}")
        assertEquals("%_ DROP TABLE expenses;", args.string("keyword"))
        assertThrows(ToolFailure::class.java) { args.only("scope") }
    }
    @Test fun parser_rejectsUnknownEscapesAndUnescapedControlCharacters() {
        listOf("{\"keyword\":\"\\q\"}", "{\"keyword\":\"a\nb\"}", "{\"keyword\":\"a\tb\"}", "{\"keyword\":\"a\u0000b\"}")
            .forEach { assertThrows(ToolFailure::class.java) { AnalysisToolJson.parse(it) } }
        assertEquals("a\nb", AnalysisToolJson.parse("{\"keyword\":\"a\\nb\"}").string("keyword"))
        assertEquals("\\q", AnalysisToolJson.parse("{\"keyword\":\"\\\\q\"}").string("keyword"))
    }
}
