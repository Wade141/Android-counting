package com.example.monthlyexpense.analysis.provider.spi

import com.example.monthlyexpense.analysis.security.api.CredentialReader

/** Used only for a private probe transport; never exposes credential write capability. */
internal interface ModelTransportFactory {
    fun create(credentials: CredentialReader): ModelTransport
}
