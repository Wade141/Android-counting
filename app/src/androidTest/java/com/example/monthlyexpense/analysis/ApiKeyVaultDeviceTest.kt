package com.example.monthlyexpense.analysis

import android.content.Context
import com.example.monthlyexpense.analysis.security.*
import com.example.monthlyexpense.analysis.security.api.CredentialException
import com.example.monthlyexpense.analysis.storage.AtomicAnalysisStorage
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Opt-in real Android Keystore check; only disposable synthetic credentials, no network. */
object ApiKeyVaultDeviceTest {
    fun verify(context: Context): JSONObject = runBlocking {
        val file = File(context.noBackupFilesDir, "analysis-keystore-test-${UUID.randomUUID()}")
        val provider = AndroidCipherKeyProvider()
        try {
            val vault = ApiKeyVault(AtomicAnalysisStorage(file), provider)
            val synthetic = "synthetic-device-key-not-a-service-credential"
            vault.put("device", "https://example.invalid", synthetic)
            val first = file.readBytes()
            check(!first.toString(Charsets.UTF_8).contains(synthetic))
            val recreated = ApiKeyVault(AtomicAnalysisStorage(file), AndroidCipherKeyProvider())
            check(recreated.read("device", "https://example.invalid") == synthetic)
            var originRejected = false
            try { recreated.read("device", "https://other.invalid") } catch (_: CredentialException) { originRejected = true }
            check(originRejected)
            recreated.put("device", "https://example.invalid", synthetic)
            check(!first.contentEquals(file.readBytes()))
            val damaged = file.readBytes().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
            file.writeBytes(damaged)
            var tamperRejected = false
            try { recreated.read("device", "https://example.invalid") } catch (_: CredentialException) { tamperRejected = true }
            check(tamperRejected)
            recreated.clear()
            check(recreated.savedProfileIds().isEmpty())
            JSONObject().put("analysisKeystoreRoundtrip", true).put("analysisOriginBinding", true)
                .put("analysisRandomNonce", true).put("analysisTamperRejected", true).put("analysisCredentialClear", true)
                .put("sdk", android.os.Build.VERSION.SDK_INT)
        } finally {
            check(file.canonicalFile.parentFile == context.noBackupFilesDir.canonicalFile)
            file.delete()
        }
    }
}
