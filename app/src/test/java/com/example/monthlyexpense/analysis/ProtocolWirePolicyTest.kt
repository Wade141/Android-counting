package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.provider.*
import com.example.monthlyexpense.analysis.provider.api.*
import com.example.monthlyexpense.analysis.settings.api.*
import org.junit.Assert.*
import org.junit.Test

class ProtocolWirePolicyTest {
    @Test fun onlyDeclaredProtocolAuthenticationCombinationsAreAccepted() {
        val policy=DefaultProtocolWirePolicy()
        for(protocol in ApiProtocol.entries) for(auth in ApiAuthScheme.entries) {
            if(protocol!=ApiProtocol.ANTHROPIC_MESSAGES && auth==ApiAuthScheme.X_API_KEY) {
                try { policy.resolve(protocol,auth); fail() } catch(e:ModelFailure) { assertEquals(ModelErrorCode.PROTOCOL,e.code) }
            } else {
                val wire=policy.resolve(protocol,auth)
                assertEquals(auth,wire.authScheme)
                assertEquals(when(protocol) { ApiProtocol.RESPONSES->"/responses"; ApiProtocol.CHAT_COMPLETIONS->"/chat/completions"; ApiProtocol.ANTHROPIC_MESSAGES->"/messages" },wire.suffix)
                assertEquals(if(protocol==ApiProtocol.ANTHROPIC_MESSAGES) "2023-06-01" else null,wire.anthropicVersion)
            }
        }
    }
}
