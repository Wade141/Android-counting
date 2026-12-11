package com.example.monthlyexpense.analysis.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

internal data class CipherRecord(val nonce: ByteArray, val ciphertext: ByteArray)

/** Binary envelope: bounded, versioned, no plaintext credential or exception text. */
internal object CredentialCodec {
    fun decode(bytes: ByteArray?): MutableMap<String, CipherRecord> {
        if (bytes == null) return linkedMapOf()
        require(bytes.size <= 524288)
        return DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readInt() == 1)
            val count = input.readInt()
            require(count in 0..20)
            val result = linkedMapOf<String, CipherRecord>()
            repeat(count) {
                val id = input.readUTF()
                require(id.matches(Regex("[A-Za-z0-9_-]{1,80}")) && id !in result)
                val nonce = ByteArray(12).also(input::readFully)
                val length = input.readInt()
                require(length in 17..8208 && length <= input.available())
                result[id] = CipherRecord(nonce, ByteArray(length).also(input::readFully))
            }
            require(input.available() == 0)
            result
        }
    }
    fun encode(records: Map<String, CipherRecord>): ByteArray {
        require(records.size <= 20)
        return ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { out ->
                out.writeInt(1); out.writeInt(records.size)
                records.forEach { (id, record) ->
                    out.writeUTF(id); out.write(record.nonce); out.writeInt(record.ciphertext.size); out.write(record.ciphertext)
                }
            }
            bytes.toByteArray()
        }
    }
}
