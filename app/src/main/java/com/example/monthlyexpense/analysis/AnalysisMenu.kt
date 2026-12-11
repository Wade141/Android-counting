package com.example.monthlyexpense.analysis

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.example.monthlyexpense.ui.menu.FeatureMenuItem

@Composable
internal fun analysisMenuItem(enabled: Boolean): FeatureMenuItem {
    val context = LocalContext.current
    return FeatureMenuItem("只读账本分析", enabled = enabled) {
        context.startActivity(Intent(context, AnalysisActivity::class.java))
    }
}
