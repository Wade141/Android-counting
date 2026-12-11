package com.example.monthlyexpense.analysis.prompt.api

sealed interface PromptValidation {
    data object Valid : PromptValidation
    data object Invalid : PromptValidation
}
object PromptDefaults {
    const val USER_PROMPT = "请用简明中文分析支出，先列工具可核对的事实，再说明趋势和建议；信息不足时明确说明。"
}
