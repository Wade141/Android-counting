package com.example.monthlyexpense.analysis.provider.spi

import com.example.monthlyexpense.analysis.settings.api.ApiProtocol
import com.example.monthlyexpense.analysis.settings.api.ApiAuthScheme

/** Pure protocol metadata. No credential or HTTP capabilities. */
internal interface ProtocolWirePolicy {
    fun resolve(protocol: ApiProtocol, auth: ApiAuthScheme): WirePolicy
}
internal data class WirePolicy(val suffix: String, val authScheme: ApiAuthScheme, val anthropicVersion: String?)
