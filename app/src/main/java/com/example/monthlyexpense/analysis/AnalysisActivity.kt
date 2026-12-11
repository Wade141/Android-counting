package com.example.monthlyexpense.analysis

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.monthlyexpense.MonthlyExpenseApplication
import com.example.monthlyexpense.analysis.ui.AnalysisScreen
import com.example.monthlyexpense.analysis.ui.AnalysisSettingsPanel
import com.example.monthlyexpense.ui.ExpenseAppTheme

/** Android lifecycle bridge; factories are the only access to application assembly. */
open class AnalysisActivity : ComponentActivity() {
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
        get() = (application as MonthlyExpenseApplication).container.analysis.activityFactory
    private lateinit var analysis: AnalysisViewModel
    private lateinit var settings: AnalysisSettingsViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        analysis = ViewModelProvider(this)[AnalysisViewModel::class.java]
        settings = ViewModelProvider(this)[AnalysisSettingsViewModel::class.java]
        setContent {
            val state by analysis.state.collectAsStateWithLifecycle()
            val configuration by settings.state.collectAsStateWithLifecycle()
            // Only the navigation flag is saved; credentials, questions and history never are.
            var editing by rememberSaveable { mutableStateOf(false) }
            val back = { settings.onBackground(); editing = false }
            BackHandler { if (editing) back() else exitAnalysis() }
            ExpenseAppTheme {
                if (editing) AnalysisSettingsPanel(configuration, settings::updateDraft, settings::saveProfile,
                    settings::testConnection, settings::editProfile, settings::activate, settings::remove,
                    settings::newProfile, settings::setEnabled, settings::editPrompt, settings::savePrompt,
                    settings::resetPrompt, settings::clearAll, back, settings::applyPreset)
                else AnalysisScreen(state, { analysis.onHostStopped(false); settings.onForeground(); editing = true },
                    analysis::setConsent, analysis::updateGrant, analysis::startNewSession, analysis::send,
                    analysis::stop, ::exitAnalysis, analysis::clearSession)
            }
        }
    }

    private fun exitAnalysis() {
        analysis.onHostStopped(false)
        settings.onBackground()
        finish()
    }

    override fun onStart() {
        super.onStart()
        settings.onForeground()
    }

    override fun onStop() {
        analysis.onHostStopped(isChangingConfigurations)
        if (!isChangingConfigurations) settings.onBackground()
        super.onStop()
    }
}
