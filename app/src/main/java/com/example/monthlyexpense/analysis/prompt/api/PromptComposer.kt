package com.example.monthlyexpense.analysis.prompt.api

import com.example.monthlyexpense.analysis.domain.SessionPromptContext

interface PromptComposer {
    fun build(context: SessionPromptContext, userPrompt: String): String
    fun validateUserPrompt(text: String): PromptValidation
}
