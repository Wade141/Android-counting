package com.example.monthlyexpense.analysis.session
import com.example.monthlyexpense.analysis.provider.api.*
internal class GuardedModelSession(private val delegate: CloudModelSession, private val admission: SessionAdmission) : CloudModelSession {
    override suspend fun generate(inputs: List<ModelInput>): ModelTurn {
        admission.check(); val result=delegate.generate(inputs); admission.check(); return result
    }
    override fun close() = delegate.close()
}
