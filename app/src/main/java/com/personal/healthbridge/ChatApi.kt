package com.personal.healthbridge

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class CoachError(val hint: String) : Exception(hint)

internal data class ChatTarget(val endpoint: String, val model: String) {
    companion object {
        fun parse(address: String, model: String): ChatTarget {
            val url = try { URI(address.trim()) } catch (_: Exception) { null }
            if (url == null || !url.scheme.equals("https", true) || url.host.isNullOrBlank() ||
                url.rawUserInfo != null || url.rawQuery != null || url.rawFragment != null ||
                url.port == 0 || url.port > 65535 || url.rawPath != url.path || url.normalize() != url)
                throw CoachError("请填写有效的 HTTPS 地址，不含账号、查询参数或片段。")
            val name = model.trim()
            if (name.length !in 1..160 || name.any { it.isISOControl() }) throw CoachError("请填写模型 ID。")
            val path = url.path.trimEnd('/')
            val route = when {
                path.isEmpty() -> "/v1/chat/completions"
                path.endsWith("/chat/completions") -> path
                path.endsWith("/responses") -> throw CoachError("请使用兼容 Chat Completions 的接口。")
                else -> "$path/chat/completions"
            }
            return ChatTarget("https://${url.rawAuthority}$route", name)
        }
    }
}

internal fun validToken(token: String) = token.length in 1..4096 && token.all { it.code in 33..126 }

internal fun payload(target: ChatTarget, preview: AdvicePreview?): String {
    fun message(role: String, text: String) = JsonObject().apply {
        addProperty("role", role)
        addProperty("content", text)
    }
    val messages = JsonArray()
    if (preview == null) messages.add(message("user", "请只回复 OK"))
    else {
        if (preview.included.isEmpty()) throw CoachError("没有可分析的数据。")
        messages.add(message("system", COACH_INSTRUCTION))
        messages.add(message("user", preview.text))
    }
    return JsonObject().apply {
        addProperty("model", target.model)
        addProperty("stream", false)
        add("messages", messages)
    }.toString()
}

internal fun decodeAnswer(raw: String): String {
    val choice = try { JsonParser.parseString(raw).asJsonObject.getAsJsonArray("choices")[0].asJsonObject }
        catch (_: Exception) { throw CoachError("响应格式不兼容，请检查模型和 Chat Completions 地址。") }
    val answer = try {
        choice.getAsJsonObject("message").get("content").asJsonPrimitive.takeIf { it.isString }?.asString?.trim()
    } catch (_: Exception) { null }
    if (answer.isNullOrBlank()) throw CoachError("模型没有返回正文，请检查模型设置。")
    if (answer.length > 24000 || choice.get("finish_reason")?.toString() == "\"length\"")
        throw CoachError("模型输出过长或被截断，请换用其他模型或缩短分析范围。")
    return answer
}

internal fun statusHint(code: Int) = "HTTP $code · " + when (code) {
    in 300..399 -> "已阻止重定向，请填写最终 HTTPS 接口地址。"
    401, 403 -> "请核对 API 密钥和模型访问权限。"
    402, 429 -> "请查看账户余额、额度或调用频率。"
    400, 404, 422 -> "请核对接口地址、模型 ID 和 Chat Completions 支持情况。"
    else -> "模型服务请求失败，请稍后再试。"
}

// The sole network entry. No redirects, application retries, diagnostic logging or disk cache.
internal class ChatApi(private val open: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection }) {
    suspend fun request(target: ChatTarget, token: String, preview: AdvicePreview?): String {
        if (ChatTarget.parse(target.endpoint, target.model) != target || !validToken(token))
            throw CoachError("接口配置无效，请重新保存。")
        val bytes = payload(target, preview).toByteArray(Charsets.UTF_8)
        return suspendCancellableCoroutine { cont ->
            val conn = open(URL(target.endpoint))
            cont.invokeOnCancellation { conn.disconnect() }
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 15000
                conn.readTimeout = 90000
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("Authorization", "Bearer $token")
                if (!cont.isActive) return@suspendCancellableCoroutine
                conn.outputStream.use { it.write(bytes) }
                val status = conn.responseCode
                if (status !in 200..299) throw CoachError(statusHint(status))
                val response = ByteArrayOutputStream()
                conn.inputStream.use { stream ->
                    val buffer = ByteArray(8192)
                    while (cont.isActive) {
                        val size = stream.read(buffer)
                        if (size < 0) break
                        if (response.size() + size > 1024 * 1024) throw CoachError("响应超出大小限制。")
                        response.write(buffer, 0, size)
                    }
                }
                val result = decodeAnswer(response.toString("UTF-8"))
                if (cont.isActive) cont.resume(result.replace(token, "••••"))
            } catch (e: Exception) {
                // Provider errors can echo request bodies or credentials. Never display them.
                val failure = when (e) {
                    is CoachError -> e
                    is SocketTimeoutException -> CoachError("连接或生成超时。请求可能已送达，重试前请留意费用。")
                    is SSLException -> CoachError("安全连接失败，请检查服务证书和系统时间。")
                    is IOException -> CoachError("网络连接失败，请检查网络和接口地址。")
                    else -> CoachError("调用未完成，请检查服务配置。")
                }
                if (cont.isActive) cont.resumeWithException(failure)
            } finally { conn.disconnect() }
        }
    }
}
