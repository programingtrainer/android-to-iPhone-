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
    val createdAt: Long,
    val attachmentId: String? = null,
    val attachmentName: String? = null,
    val attachmentMimeType: String? = null,
    val attachmentSize: Long? = null,
    val attachmentChunkCount: Int? = null,
    val editedAt: Long? = null,
    val deletedAt: Long? = null,
    val deliveredAt: Long? = null,
    val readAt: Long? = null
)

data class NexaMe(val deviceId: String, val username: String?, val isAdmin: Boolean)
data class NexaConversation(val conversationId: String, val peerDeviceId: String, val peerName: String, val lastSeenAt: Long, val online: Boolean)
data class NexaPeerStatus(val deviceId: String?, val name: String, val lastSeenAt: Long, val online: Boolean)
data class NexaUserResult(val deviceId: String, val username: String, val online: Boolean)
data class NexaAdminUser(val deviceId: String, val username: String?, val createdAt: Long, val lastSeenAt: Long, val online: Boolean)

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

    suspend fun me(): NexaMe = withContext(Dispatchers.IO) {
        ensureDevice()
        val r = request("GET", "/v1/me")
        NexaMe(r.getString("deviceId"), r.optString("username").takeIf { it.isNotBlank() && it != "null" }, r.optBoolean("isAdmin"))
    }

    suspend fun checkUsernameAvailable(name: String): Boolean = withContext(Dispatchers.IO) {
        ensureDevice()
        request("GET", "/v1/username/availability?username=" + java.net.URLEncoder.encode(name, "UTF-8")).optBoolean("available")
    }

    suspend fun setUsername(name: String): NexaMe = withContext(Dispatchers.IO) {
        ensureDevice()
        val r = request("POST", "/v1/username", JSONObject().put("username", name))
        NexaMe(deviceId.orEmpty(), r.getString("username"), r.optBoolean("isAdmin"))
    }

    suspend fun searchUsers(query: String): List<NexaUserResult> = withContext(Dispatchers.IO) {
        ensureDevice()
        val rows = request("GET", "/v1/users/search?q=" + java.net.URLEncoder.encode(query, "UTF-8")).getJSONArray("users")
        (0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            NexaUserResult(row.getString("deviceId"), row.getString("username"), row.optInt("online") == 1)
        }
    }

    suspend fun startConversation(username: String): String = withContext(Dispatchers.IO) {
        ensureDevice()
        request("POST", "/v1/conversations/start", JSONObject().put("username", username)).getString("conversationId")
    }

    suspend fun adminListUsers(): List<NexaAdminUser> = withContext(Dispatchers.IO) {
        ensureDevice()
        val rows = request("GET", "/v1/admin/users").getJSONArray("users")
        (0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            NexaAdminUser(row.getString("deviceId"), row.optString("username").takeIf { it.isNotBlank() && it != "null" },
                row.getLong("createdAt"), row.optLong("lastSeenAt"), row.optInt("online") == 1)
        }
    }

    suspend fun adminBanUser(targetDeviceId: String) = withContext(Dispatchers.IO) {
        ensureDevice()
        request("DELETE", "/v1/admin/users/$targetDeviceId")
    }

    suspend fun getConversations(): List<NexaConversation> = withContext(Dispatchers.IO) {
        ensureDevice()
        val rows = request("GET", "/v1/conversations").getJSONArray("conversations")
        (0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            NexaConversation(row.getString("conversationId"), row.optString("peerDeviceId"),
                row.optString("peerName", "مستخدم Nexa"), row.optLong("lastSeenAt"), row.optInt("online") == 1)
        }
    }

    suspend fun getPeerStatus(conversationId: String): NexaPeerStatus = withContext(Dispatchers.IO) {
        ensureDevice()
        val peer = request("GET", "/v1/conversations/$conversationId/status").optJSONObject("peer")
        NexaPeerStatus(peer?.optString("deviceId"), peer?.optString("name") ?: "مستخدم Nexa",
            peer?.optLong("lastSeenAt") ?: 0L, peer?.optInt("online") == 1)
    }

    suspend fun renameChatDevice(conversationId: String, name: String) = withContext(Dispatchers.IO) {
        ensureDevice()
        request("PATCH", "/v1/conversations/$conversationId/peer-alias", JSONObject().put("name", name))
    }

    suspend fun clearChat(conversationId: String) = withContext(Dispatchers.IO) {
        ensureDevice()
        request("POST", "/v1/conversations/$conversationId/clear", JSONObject())
    }

    suspend fun removePairedDevice(conversationId: String) = withContext(Dispatchers.IO) {
        ensureDevice()
        request("DELETE", "/v1/conversations/$conversationId/device")
    }

    suspend fun editMessage(conversationId: String, messageId: String, body: String) = withContext(Dispatchers.IO) {
        ensureDevice()
        request("PATCH", "/v1/conversations/$conversationId/messages/$messageId", JSONObject().put("body", body))
    }

    suspend fun deleteMessage(conversationId: String, messageId: String) = withContext(Dispatchers.IO) {
        ensureDevice()
        request("DELETE", "/v1/conversations/$conversationId/messages/$messageId")
    }

    suspend fun markRead(conversationId: String) = withContext(Dispatchers.IO) {
        ensureDevice()
        request("POST", "/v1/conversations/$conversationId/read", JSONObject())
    }

    fun signOut() {
        prefs.edit().clear().apply()
        runCatching {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            keyStore.deleteEntry("nexa_device_token")
        }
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
        val result = request("GET", "/v1/conversations/$conversationId/messages?after=$after&afterId=$afterId&limit=150")
        val array = result.getJSONArray("messages")
        (0 until array.length()).map { array.getJSONObject(it).toNexaMessage() }
    }

    suspend fun uploadAttachment(conversationId: String, name: String, mimeType: String, data: ByteArray) = withContext(Dispatchers.IO) {
        require(data.isNotEmpty() && data.size <= 25 * 1024 * 1024) { "File must be 25 MB or smaller." }
        ensureDevice()
        val init = request("POST", "/v1/conversations/$conversationId/attachments",
            JSONObject().put("name", name).put("mimeType", mimeType).put("size", data.size)
                .put("clientMessageId", UUID.randomUUID().toString().replace("-", "")))
        val id = init.getString("attachmentId")
        val chunkSize = init.getInt("chunkSize")
        val count = init.getInt("chunkCount")
        for (index in 0 until count) {
            val start = index * chunkSize
            val end = minOf(data.size, start + chunkSize)
            requestBytes("PUT", "/v1/attachments/$id/chunks/$index", data.copyOfRange(start, end))
        }
        request("POST", "/v1/attachments/$id/complete", JSONObject())
    }

    suspend fun downloadAttachment(message: NexaMessage): ByteArray = withContext(Dispatchers.IO) {
        val id = requireNotNull(message.attachmentId)
        val count = requireNotNull(message.attachmentChunkCount)
        val output = java.io.ByteArrayOutputStream(message.attachmentSize?.toInt() ?: 0)
        for (index in 0 until count) output.write(requestBytes("GET", "/v1/attachments/$id/chunks/$index"))
        output.toByteArray()
    }

    private fun requestBytes(method: String, path: String, bytes: ByteArray? = null): ByteArray {
        val connection = (URL(ApiConfig.BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("Accept", "application/octet-stream")
            token?.let { setRequestProperty("Authorization", "Bearer $it") }
            if (bytes != null) { doOutput = true; setRequestProperty("Content-Type", "application/octet-stream") }
        }
        try {
            if (bytes != null) connection.outputStream.use { it.write(bytes) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            if (connection.responseCode !in 200..299) throw IllegalStateException(stream?.bufferedReader()?.use { it.readText() } ?: "Attachment transfer failed")
            return stream?.use { it.readBytes() } ?: ByteArray(0)
        } finally { connection.disconnect() }
    }

    private fun JSONObject.toNexaMessage() = NexaMessage(
        id = getString("id"),
        senderDeviceId = getString("senderDeviceId"),
        clientMessageId = getString("clientMessageId"),
        body = optString("body"),
        createdAt = getLong("createdAt"),
        attachmentId = optString("attachmentId").takeIf { it.isNotBlank() && it != "null" },
        attachmentName = optString("attachmentName").takeIf { it.isNotBlank() && it != "null" },
        attachmentMimeType = optString("attachmentMimeType").takeIf { it.isNotBlank() && it != "null" },
        attachmentSize = if (isNull("attachmentSize")) null else optLong("attachmentSize"),
        attachmentChunkCount = if (isNull("attachmentChunkCount")) null else optInt("attachmentChunkCount"),
        editedAt = if (isNull("editedAt")) null else optLong("editedAt"),
        deletedAt = if (isNull("deletedAt")) null else optLong("deletedAt"),
        deliveredAt = if (isNull("deliveredAt")) null else optLong("deliveredAt"),
        readAt = if (isNull("readAt")) null else optLong("readAt")
    )

    private fun request(method: String, path: String, body: JSONObject? = null, authenticated: Boolean = true): JSONObject {
        val connection = (URL(ApiConfig.BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") setRequestProperty("X-HTTP-Method-Override", "PATCH")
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
