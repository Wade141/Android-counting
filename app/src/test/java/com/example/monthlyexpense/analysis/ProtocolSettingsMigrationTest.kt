package com.example.monthlyexpense.analysis

import com.example.monthlyexpense.analysis.settings.*
import com.example.monthlyexpense.analysis.settings.api.*
import com.example.monthlyexpense.analysis.settings.spi.SettingsDocument
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], application=android.app.Application::class)
class ProtocolSettingsMigrationTest {
    @Test fun notYetImplementedProtocolOrAuthenticationNeverFallsBackToBearer() = runTest {
        var reads=0
        val transport=com.example.monthlyexpense.analysis.provider.ModelHttpTransport(object:com.example.monthlyexpense.analysis.security.api.CredentialReader {
            override suspend fun read(profileId:String,origin:String):String { reads++; return "synthetic" }
        })
        for(profile in listOf(modelProfile(ApiProtocol.ANTHROPIC_MESSAGES),modelProfile().copy(authScheme=ApiAuthScheme.X_API_KEY))) {
            try { transport.post(profile,"/responses","{}"); fail() }
            catch(e:com.example.monthlyexpense.analysis.provider.api.ModelFailure) {
                assertEquals(com.example.monthlyexpense.analysis.provider.api.ModelErrorCode.PROTOCOL,e.code)
            }
        }
        assertEquals(0,reads)
    }
    @Test fun versionTwoPreservesExplicitProtocolAndRejectsInvalidAuthentication() = runTest {
        for (protocol in ApiProtocol.entries) for (auth in ApiAuthScheme.entries) {
            val json=JSONObject(legacySettings().toString(Charsets.UTF_8)).put("version",2)
            val row=json.getJSONArray("profiles").getJSONObject(0)
            row.remove("preset"); row.put("protocol",protocol.name).put("authScheme",auth.name)
            val doc=Document(json.toString().toByteArray())
            if(protocol!=ApiProtocol.ANTHROPIC_MESSAGES && auth==ApiAuthScheme.X_API_KEY) {
                try { AnalysisSettingsStore(doc).load(); fail() } catch(_:SettingsReadException) { }
            } else {
                val loaded=AnalysisSettingsStore(doc).load().profiles.single()
                assertEquals(protocol,loaded.protocol); assertEquals(auth,loaded.authScheme)
            }
            assertEquals(0,doc.writes)
        }
        assertFalse(ModelProfile::class.java.declaredFields.any { it.name=="preset" })
    }
    private class Document(var bytes:ByteArray):SettingsDocument {
        var writes=0
        override suspend fun readSettings()=bytes.copyOf()
        override suspend fun writeSettings(value:ByteArray) { writes++; bytes=value.copyOf() }
    }
    @Test fun allLegacyPresetsLoadWithoutWritesAndSaveAsVersionTwo() = runTest {
        for ((preset,protocol) in listOf("OPENAI" to "RESPONSES","DEEPSEEK" to "CHAT_COMPLETIONS","CUSTOM" to "CHAT_COMPLETIONS")) {
            val original=legacySettings(preset,protocol)
            val document=Document(original)
            val store=AnalysisSettingsStore(document)
            val loaded=store.load()
            assertEquals(loaded,store.load()); assertEquals(0,document.writes)
            assertArrayEquals(original,document.bytes)
            assertEquals("p",loaded.activeProfileId); assertTrue(loaded.enabled)
            assertEquals("偏好",loaded.userPrompt)
            assertEquals(7L,loaded.profiles.single().revision)
            assertEquals(protocol,loaded.profiles.single().protocol.name)
            store.save(loaded)
            val encoded=JSONObject(document.bytes.toString(Charsets.UTF_8))
            assertEquals(2,encoded.getInt("version"))
            val row=encoded.getJSONArray("profiles").getJSONObject(0)
            assertFalse(row.has("preset")); assertEquals("BEARER",row.getString("authScheme"))
            assertEquals(loaded,store.load())
        }
    }
    @Test fun corruptLegacyOrFutureDocumentsAreNotOverwrittenOrDefaulted() = runTest {
        for (bad in listOf(
            legacySettings("OPENAI","CHAT_COMPLETIONS"), legacySettings("UNKNOWN","RESPONSES"),
            legacySettings().toString(Charsets.UTF_8).replace("\"version\":1","\"version\":99").toByteArray(),
            "{}".toByteArray())) {
            val document=Document(bad)
            try { AnalysisSettingsStore(document).load(); fail("accepted invalid document") }
            catch (_:SettingsReadException) { }
            assertEquals(0,document.writes); assertArrayEquals(bad,document.bytes)
        }
    }
}

internal fun legacySettings(preset:String="OPENAI",protocol:String="RESPONSES") =
    """{"version":1,"profiles":[{"id":"p","name":"Legacy","preset":"$preset","protocol":"$protocol","root":"https://example.com/v1","model":"model","revision":7}],"active":"p","prompt":"偏好","enabled":true}""".toByteArray(Charsets.UTF_8)
