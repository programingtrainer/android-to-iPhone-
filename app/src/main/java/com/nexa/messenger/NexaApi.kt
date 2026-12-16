package com.nexa.messenger

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class NexaMessage(
    val id: String,
    val senderDeviceId: String,
    val clientMessageId: String,
    val body: String,
    val createdAt: Long
)

data class PairingStatus(val status: String, val conversationId: String?)

class NexaApi(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("nexa_session", Context.MODE_PRIVATE)
    val deviceId: String? get() = prefs.getString("device_id", null)
    private var token: String?
        get() = prefs.getString("device_token_enc", null)?.let { encrypted ->
            runCatching {
                val parts = encrypted.split(":")
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
                String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
            }.getOrNull()
        }
        set(value) {
            if (value == null) { prefs.edit().remove("device_token_enc").apply(); return }
            runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
                val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
                val encrypted = Base64.encodeToString(cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
                prefs.edit().putString("device_token_enc", "$iv:$encrypted").apply()
            }.getOrThrow()
        }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey("nexa_device_token", null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            "nexa_device_token",
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }

    suspend fun ensureDevice(): String = withContext(Dispatchers.IO) {
        token?.let { return@withContext it }
        val response = request("POST", "/v1/devices", authenticated = false)
        val newToken = response.getString("token")
        prefs.edit().putString("device_id", response.getString("deviceId")).apply()
        token = newToken
        newToken
    }

    suspend fun createPairingCode(): JSONObject = withContext(Dispatchers.IO) {
        ensureDevice()
        request("POST", "/v1/pairing-codes")
    }

    suspend fun pairingStatus(code: String): PairingStatus = withContext(Dispatchers.IO) {
        ensureDevice()
        val result = request("GET", "/v1/pairing-codes/status?code=$code")
        PairingStatus(result.optString("status"), result.optString("conversationId").takeIf { it.isNotBlank() && it != "null" })
    }

    suspend fun claimCode(code: String): String = withContext(Dispatchers.IO) {
        ensureDevice()
        request("POST", "/v1/pairing-codes/claim", JSONObject().put("code", code))
            .getString("conversationId")
    }

    suspend fun sendMessage(conversationId: String, body: String): NexaMessage = withContext(Dispatchers.IO) {
        ensureDevice()
        val result = request("POST", "/v1/conversations/$conversationId/messages",
            JSONObject().put("body", body).put("clientMessageId", UUID.randomUUID().toString().replace("-", "")))
            .getJSONObject("message")
        result.toNexaMessage()
    }

    suspend fun getMessages(conversationId: String, after: Long = 0L, afterId: String = ""): List<NexaMessage> = withContext(Dispatchers.IO) {
        ensureDevice()
        val result = request("GET", "/v1/conversations/$conversationId/messages?after=$after&afterId=$afterId&limit=100")
        val array = result.getJSONArray("messages")
        (0 until array.length()).map { array.getJSONObject(it).toNexaMessage() }
    }

    private fun JSONObject.toNexaMessage() = NexaMessage(
        id = getString("id"),
        senderDeviceId = getString("senderDeviceId"),
        clientMessageId = getString("clientMessageId"),
        body = getString("body"),
        createdAt = getLong("createdAt")
    )

    private fun request(method: String, path: String, body: JSONObject? = null, authenticated: Boolean = true): JSONObject {
        val connection = (URL(ApiConfig.BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/json")
            if (authenticated) token?.let { setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = if (text.isBlank()) JSONObject() else JSONObject(text)
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException(json.optString("error", "Request failed (HTTP ${connection.responseCode})"))
            }
            return json
        } finally {
            connection.disconnect()
        }
    }
}
