package io.nekohasekai.sfa.utils

import android.util.Base64
import libbox.Libbox
import io.nekohasekai.sfa.Application
import io.nekohasekai.sfa.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

class SubscriptionFetcher {
    sealed class Result {
        data class Success(
            val json: String,
            val etag: String?,
            val lastModified: String?,
        ) : Result()

        object NotModified : Result()

        data class Error(val message: String) : Result()
    }

    suspend fun fetch(url: String, etag: String?, lastModified: String?): Result =
        withContext(Dispatchers.IO) {
            val context = Application.application
            try {
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 20000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", HTTPClient.userAgent)
                    setRequestProperty("Accept-Encoding", "gzip")
                    if (!etag.isNullOrBlank()) {
                        setRequestProperty("If-None-Match", etag)
                    }
                    if (!lastModified.isNullOrBlank()) {
                        setRequestProperty("If-Modified-Since", lastModified)
                    }
                }
                try {
                    val responseCode = connection.responseCode
                    if (responseCode == HttpURLConnection.HTTP_NOT_MODIFIED) {
                        return@withContext Result.NotModified
                    }
                    if (responseCode !in 200..299) {
                        return@withContext Result.Error(
                            context.getString(R.string.error_profile_fetch_http, responseCode),
                        )
                    }

                    val inputStream = BufferedInputStream(connection.inputStream)
                    val encoding = connection.contentEncoding?.lowercase()
                    val stream =
                        if (encoding != null && encoding.contains("gzip")) {
                            GZIPInputStream(inputStream)
                        } else {
                            inputStream
                        }
                    val body = stream.bufferedReader(Charsets.UTF_8).use { reader -> reader.readText() }

                    val parsed = parseJson(body)
                    if (parsed is Result.Error) {
                        return@withContext parsed
                    }
                    parsed as Result.Success

                    return@withContext Result.Success(
                        json = parsed.json,
                        etag = connection.getHeaderField("ETag"),
                        lastModified = connection.getHeaderField("Last-Modified"),
                    )
                } finally {
                    connection.disconnect()
                }
            } catch (_: Exception) {
                Result.Error(context.getString(R.string.error_profile_fetch_failed))
            }
        }

    private fun parseJson(body: String): Result {
        val context = Application.application
        val trimmed = body.trim().trimStart('\uFEFF')
        if (trimmed.startsWith("{")) {
            return validateJson(trimmed)
        }

        val decoded = decodeBase64(trimmed)
        if (decoded == null) {
            return if (hasSubscriptionLinks(trimmed)) {
                parseSubscriptionList(trimmed)
            } else {
                Result.Error(context.getString(R.string.error_unsupported_format))
            }
        }
        val decodedTrimmed = decoded.trim().trimStart('\uFEFF')
        if (!decodedTrimmed.startsWith("{")) {
            return if (hasSubscriptionLinks(trimmed)) {
                parseSubscriptionList(trimmed)
            } else {
                Result.Error(context.getString(R.string.error_unsupported_format))
            }
        }
        return validateJson(decodedTrimmed)
    }

    private fun decodeBase64(input: String): String? {
        val decoded =
            try {
                String(Base64.decode(input, Base64.DEFAULT), Charsets.UTF_8)
            } catch (_: Exception) {
                null
            }
        if (decoded != null) return decoded
        return try {
            String(
                Base64.decode(
                    input,
                    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
                ),
                Charsets.UTF_8,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun validateJson(json: String): Result {
        val context = Application.application
        return try {
            JSONObject(json)
            Result.Success(json, null, null)
        } catch (_: Exception) {
            Result.Error(context.getString(R.string.error_invalid_json))
        }
    }

    private fun hasSubscriptionLinks(text: String): Boolean {
        return text.lineSequence()
            .map { it.trim().lowercase() }
            .any {
                it.startsWith("vless://") ||
                    it.startsWith("vmess://") ||
                    it.startsWith("ss://") ||
                    it.startsWith("trojan://")
            }
    }

    private fun parseSubscriptionList(text: String): Result {
        val context = Application.application
        return try {
            val content = Libbox.decodeProfileContent(text.toByteArray())
            val config = content.config
            if (config.isNullOrBlank()) {
                Result.Error(context.getString(R.string.error_subscription_import_failed))
            } else {
                when (val validated = validateJson(config)) {
                    is Result.Success -> validated
                    is Result.Error ->
                        Result.Error(context.getString(R.string.error_subscription_import_failed))
                    else -> Result.Error(context.getString(R.string.error_subscription_import_failed))
                }
            }
        } catch (_: Exception) {
            Result.Error(context.getString(R.string.error_subscription_import_failed))
        }
    }
}
