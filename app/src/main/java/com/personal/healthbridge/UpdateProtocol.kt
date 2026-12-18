package com.personal.healthbridge

import com.google.gson.JsonParser
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal const val UPDATE_REPO = "a1070503737-dev/HealthBridge"
internal const val RELEASE_PAGE = "https://github.com/$UPDATE_REPO/releases"
private const val API_ROOT = "https://api.github.com/repos/$UPDATE_REPO"
private const val APK_LIMIT = 100 * 1024 * 1024L
private val TAG = Regex("""v(\d{1,6}\.\d{1,6}\.\d{1,6})""")
private val COMMIT = Regex("[a-f0-9]{40}")
private val HASH = Regex("[a-f0-9]{64}")

internal class UpdateError(val hint: String) : Exception(hint)

internal data class UpdateRelease(val version: String, val commit: String?, val notes: String) {
    val filename get() = "HealthLink-$version.apk"
}

internal data class ApkInfo(val packageName: String, val version: String, val code: Long, val signers: Set<String>)

internal fun compareVersions(left: String, right: String): Int {
    fun components(value: String): List<Int> {
        if (!TAG.matches("v$value")) throw UpdateError("版本格式无法识别。")
        return value.split('.').map { it.toInt() }
    }
    val a = components(left)
    val b = components(right)
    for (i in 0..2) if (a[i] != b[i]) return a[i].compareTo(b[i])
    return 0
}

internal fun validateApk(current: ApkInfo, candidate: ApkInfo, expectedVersion: String?) {
    if (candidate.packageName != current.packageName) throw UpdateError("包名不匹配，已拒绝安装。")
    if (candidate.signers.isEmpty() || current.signers != candidate.signers)
        throw UpdateError("签名与已安装的 HealthLink 不一致，已拒绝安装。请勿卸载旧版。")
    if (candidate.code <= current.code || compareVersions(candidate.version, current.version) <= 0)
        throw UpdateError("安装包版本没有高于当前版本。")
    if (expectedVersion != null && candidate.version != expectedVersion)
        throw UpdateError("安装包版本和发行版本不一致。")
}

// Only trust file names and immutable commit IDs, never URLs from release notes.
internal fun newestRelease(json: String, installed: String): UpdateRelease? {
    val obj = JsonParser.parseString(json).asJsonObject
    if (obj.get("draft")?.asBoolean != false || obj.get("prerelease")?.asBoolean != false)
        throw UpdateError("未找到正式发行版。")
    val version = TAG.matchEntire(obj.get("tag_name")?.asString.orEmpty())?.groupValues?.get(1)
        ?: throw UpdateError("无法识别正式版标签。")
    if (compareVersions(version, installed) <= 0) return null
    val notes = obj.get("body")?.takeUnless { it.isJsonNull }?.asString.orEmpty().lineSequence()
        .filter { it.startsWith("- ") }.take(7).joinToString("\n") { "• " + it.removePrefix("- ").replace("**", "") }
        .take(1200)
    val assets = obj.getAsJsonArray("assets")?.map { it.asJsonObject.get("name").asString }.orEmpty()
    val commit = if ("HealthLink-$version.apk" in assets && "SHA256SUMS.txt" in assets) null
        else obj.get("target_commitish")?.asString?.takeIf(COMMIT::matches)
            ?: throw UpdateError("新版缺少安装包或校验文件，请前往发行页。")
    return UpdateRelease(version, commit, notes)
}

internal fun releaseHash(text: String, filename: String): String {
    val rows = text.lineSequence().map { it.trim().split(Regex("\\s+"), limit = 2) }
        .filter { it.size == 2 && it[1] == filename }.toList()
    return rows.singleOrNull()?.first()?.lowercase()?.takeIf(HASH::matches)
        ?: throw UpdateError("校验文件中没有唯一匹配的 SHA-256。")
}

internal fun ByteArray.hexDigest() = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal suspend fun streamApk(
    input: InputStream, output: OutputStream, expected: String?, length: Long,
    progress: (Long, Long) -> Unit
): String {
    if (length > APK_LIMIT) throw UpdateError("安装包超过 100 MiB 限制。")
    val md = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(65536)
    var total = 0L
    var last = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val n = input.read(buffer)
        if (n < 0) break
        total += n
        if (total > APK_LIMIT) throw UpdateError("安装包超过 100 MiB 限制。")
        md.update(buffer, 0, n)
        output.write(buffer, 0, n)
        if (total - last >= 256 * 1024) {
            progress(total, length)
            last = total
        }
    }
    if (total == 0L || (length >= 0 && length != total)) throw UpdateError("安装包不完整，请重新下载。")
    val actual = md.digest().hexDigest()
    if (expected != null && actual != expected) throw UpdateError("SHA-256 校验失败，已丢弃文件。")
    progress(total, total)
    return actual
}

internal class ReleaseClient(
    private val open: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection }
) {
    private val hosts = setOf("api.github.com", "github.com", "raw.githubusercontent.com",
        "release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com")

    private suspend fun <T> get(path: String, raw: Boolean, read: suspend (InputStream, Long) -> T): T {
        var url = URL(path)
        repeat(6) {
            currentCoroutineContext().ensureActive()
            if (url.protocol != "https" || url.host !in hosts || url.userInfo != null ||
                (url.port != -1 && url.port != 443)) throw UpdateError("已阻止非 GitHub 下载地址。")
            val conn = open(url)
            try {
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.setRequestProperty("User-Agent", "HealthLink-Android")
                if (!raw) conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("Accept-Encoding", "identity")
                when (val code = conn.responseCode) {
                    200 -> return conn.inputStream.use { read(it, conn.contentLengthLong) }
                    301, 302, 303, 307, 308 -> url = URL(url, conn.getHeaderField("Location")
                        ?: throw UpdateError("GitHub 重定向地址为空。"))
                    403, 429 -> throw UpdateError("GitHub 拒绝访问或请求过于频繁，请稍后再试。")
                    404 -> throw UpdateError("未找到公开正式版或发布文件，请检查发行页。")
                    else -> throw UpdateError("GitHub 请求失败（HTTP $code），请稍后再试。")
                }
            } finally { conn.disconnect() }
        }
        throw UpdateError("GitHub 重定向次数过多。")
    }

    private suspend fun text(path: String, raw: Boolean, limit: Int): String = get(path, raw) { input, _ ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            if (output.size() + n > limit) throw UpdateError("GitHub 返回内容过大。")
            output.write(buffer, 0, n)
        }
        output.toString("UTF-8")
    }

    suspend fun check(current: String) = newestRelease(text("$API_ROOT/releases/latest", false, 2 * 1024 * 1024), current)

    suspend fun download(release: UpdateRelease, output: OutputStream, progress: (Long, Long) -> Unit): String {
        if (release.commit != null && !COMMIT.matches(release.commit) || !TAG.matches("v${release.version}"))
            throw UpdateError("发行信息格式无效。")
        fun path(name: String) = if (release.commit == null)
            "$RELEASE_PAGE/download/v${release.version}/$name"
        else "https://raw.githubusercontent.com/$UPDATE_REPO/${release.commit}/artifacts/$name"
        val expected = releaseHash(text(path("SHA256SUMS.txt"), true, 8192), release.filename)
        return get(path(release.filename), true) { input, length ->
            streamApk(input, output, expected, length, progress)
        }
    }
}
