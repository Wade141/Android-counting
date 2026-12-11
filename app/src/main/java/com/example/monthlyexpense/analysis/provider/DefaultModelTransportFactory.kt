package com.example.monthlyexpense.analysis.provider

import com.example.monthlyexpense.analysis.provider.spi.*
import com.example.monthlyexpense.analysis.security.api.CredentialReader

internal class DefaultModelTransportFactory : ModelTransportFactory {
    override fun create(credentials: CredentialReader): ModelTransport = ModelHttpTransport(credentials)
}
