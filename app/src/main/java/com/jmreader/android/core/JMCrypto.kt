package com.jmreader.android.core

import android.util.Base64
import org.json.JSONObject
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class JMCryptoException(message: String, cause: Throwable? = null) : Exception(message, cause)

object JMCrypto {
    const val DEFAULT_APP_VERSION = "2.1.15"
    const val TOKEN_SECRET = "185Hcomic3PAPP7R"
    const val SCRAMBLE_TOKEN_SECRET = "18comicAPPContent"
    const val DATA_SECRET = "185Hcomic3PAPP7R"
    const val DOMAIN_SERVER_SECRET = "diosfjckwpqpdfjkvnqQjsik"

    fun md5Hex(text: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun tokenAndParam(
        timestamp: Long,
        appVersion: String = DEFAULT_APP_VERSION,
        secret: String = TOKEN_SECRET
    ): Pair<String, String> {
        val token = md5Hex("$timestamp$secret")
        val param = "$timestamp,$appVersion"
        return token to param
    }

    fun decryptResponseData(
        base64String: String,
        timestamp: Long,
        secret: String = DATA_SECRET
    ): ByteArray = decryptBase64(base64String, keySource = "$timestamp$secret")

    fun decryptDomainServerText(rawText: String): List<String> {
        var idx = 0
        while (idx < rawText.length && rawText[idx].code > 0x7F) {
            idx++
        }
        val cleaned = rawText.substring(idx)
        val plainBytes = decryptBase64(cleaned, keySource = DOMAIN_SERVER_SECRET)
        val obj = JSONObject(String(plainBytes, Charsets.UTF_8))
        val servers = obj.optJSONArray("Server") ?: return emptyList()
        val seen = LinkedHashSet<String>()
        for (i in 0 until servers.length()) {
            val domain = servers.optString(i)
                .trim()
                .replace("https://", "")
                .replace("http://", "")
                .trim('/')
            if (domain.isNotEmpty()) {
                seen.add(domain)
            }
        }
        return seen.toList()
    }

    private fun decryptBase64(base64String: String, keySource: String): ByteArray {
        val cleaned = base64String
            .replace("\n", "")
            .replace("\r", "")
            .trim()
        val encrypted = try {
            Base64.decode(cleaned, Base64.DEFAULT)
        } catch (e: IllegalArgumentException) {
            throw JMCryptoException("接口返回数据 Base64 解码失败", e)
        }

        return try {
            val keyBytes = md5Hex(keySource).toByteArray(Charsets.UTF_8)
            val keySpec = SecretKeySpec(keyBytes, "AES")
            val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec)
            cipher.doFinal(encrypted)
        } catch (e: Exception) {
            throw JMCryptoException("接口 AES 解密失败: ${e.message}", e)
        }
    }
}
