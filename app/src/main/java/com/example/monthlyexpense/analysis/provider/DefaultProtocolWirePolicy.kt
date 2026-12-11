package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.spi.*
import com.example.monthlyexpense.analysis.provider.api.ModelFailure
import com.example.monthlyexpense.analysis.provider.api.ModelErrorCode
import com.example.monthlyexpense.analysis.settings.api.*

internal class DefaultProtocolWirePolicy : ProtocolWirePolicy {
    override fun resolve(protocol: ApiProtocol, auth: ApiAuthScheme): WirePolicy {
        if (protocol != ApiProtocol.ANTHROPIC_MESSAGES && auth != ApiAuthScheme.BEARER) throw ModelFailure(ModelErrorCode.PROTOCOL)
        return when (protocol) {
            ApiProtocol.RESPONSES -> WirePolicy("/responses",auth,null)
            ApiProtocol.CHAT_COMPLETIONS -> WirePolicy("/chat/completions",auth,null)
            ApiProtocol.ANTHROPIC_MESSAGES -> WirePolicy("/messages",auth,"2023-06-01")
        }
    }
}
