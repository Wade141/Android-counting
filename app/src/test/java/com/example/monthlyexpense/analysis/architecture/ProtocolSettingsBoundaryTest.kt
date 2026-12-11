package com.example.monthlyexpense.analysis.architecture

import com.example.monthlyexpense.analysis.ProviderPresetDefinition
import com.example.monthlyexpense.analysis.settings.SettingsDocumentCodec
import org.junit.Assert.*
import org.junit.Test

class ProtocolSettingsBoundaryTest {
    @Test fun protocolPublicPortsAndUiCannotLeakJsonOrTransport() {
        for(owner in listOf("provider/api/IllegalJson","provider/spi/IllegalJson"))
            assertTrue(owner,violations(EngineJsonFixture::class.java,owner).isNotEmpty())
        assertTrue(violations(ProviderHttpFixture::class.java,"ui/IllegalTransport").isNotEmpty())
        assertTrue(violations(ProviderConcreteFixture::class.java,"ui/IllegalProvider").isNotEmpty())
    }

    @Test fun presetCatalogCannotAcquireKeysNetworkOrSettingsCommands() {
        for(owner in listOf("ProviderPresetCatalog","ProviderPresetDefinition","StaticProviderPresetCatalog")) {
            for(type in listOf(CredentialReaderFixture::class.java,NetworkBodyFixture::class.java,SettingsCommandsFixture::class.java))
                assertTrue("$owner ${type.name}",violations(type,owner).isNotEmpty())
        }
    }
    @Test fun protocolCodecsCannotAcquireCredentialsOrSessionCapabilities() {
        for(owner in listOf("provider/AnthropicMessagesCodec","provider/ChatCompletionsCodec","provider/ResponsesCodec")) {
            for(type in listOf(CredentialReaderFixture::class.java,ProviderSessionFixture::class.java,NetworkBodyFixture::class.java))
                assertTrue("$owner ${type.name}",violations(type,owner).isNotEmpty())
        }
    }
    @Test fun wirePolicyCannotReadKeysOrAcquireTransport() {
        for(owner in listOf("provider/DefaultProtocolWirePolicy","provider/spi/ProtocolWirePolicy","provider/spi/WirePolicy")) {
            assertTrue(owner,violations(CredentialReaderFixture::class.java,owner).isNotEmpty())
            assertTrue(owner,violations(NetworkBodyFixture::class.java,owner).isNotEmpty())
        }
    }
    private val root="com/example/monthlyexpense/analysis/"
    private fun violations(type:Class<*>,owner:String)=AnalysisDependencyRules.violations(
        AnalysisClassScanner.scan(AnalysisClassScanner.bytes(type),root+owner))
    @Test fun migrationCodecCannotAcquireCredentialOrNetworkCapabilities() {
        for(type in listOf(CredentialWriterFixture::class.java,CredentialReaderFixture::class.java,
            NetworkBodyFixture::class.java,AndroidFieldFixture::class.java)) {
            assertTrue(type.name,violations(type,"settings/SettingsDocumentCodec").isNotEmpty())
        }
        assertEquals(emptyList<String>(),violations(SettingsDocumentCodec::class.java,"settings/SettingsDocumentCodec"))
    }
    @Test fun providerAndCoreCannotDependOnFeaturePresets() {
        for(owner in listOf("provider/IllegalPreset","settings/IllegalPreset","runtime/IllegalPreset","engine/IllegalPreset"))
            assertTrue(owner,violations(PresetFixture::class.java,owner).isNotEmpty())
    }
}
internal class PresetFixture(val preset:ProviderPresetDefinition)
