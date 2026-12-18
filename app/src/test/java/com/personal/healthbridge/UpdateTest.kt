package com.personal.healthbridge

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.URL
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

class UpdateTest {
    private val commit = "1".repeat(40)
    private val release = """{"tag_name":"v0.4.3","draft":false,"prerelease":false,"target_commitish":"$commit","body":"- 更新","assets":[]}"""
    private val name = "HealthLink-0.4.3.apk"
    private val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val current = ApkInfo("com.personal.healthbridge","0.4.2",9,setOf("cert"))
    private val next = current.copy(version = "0.4.3", code = 10)
    private fun reject(f: () -> Unit) { assertThrows(UpdateError::class.java) { f() } }

    @Test fun numericVersions() {
        assertTrue(compareVersions("0.10.0","0.9.9") > 0)
        assertNull(newestRelease(release,"0.4.3"))
        assertNull(newestRelease(release,"1.0.0"))
        assertEquals("• 更新", newestRelease(release,"0.4.2")?.notes)
    }

    @Test fun stableOnly() {
        listOf(release.replaceFirst("false","true"), release.replace("release\":false","release\":true"),
            release.replace("v0.4.3","v0.4.3-debug"), release.replace(commit,"main")).forEach {
            reject { newestRelease(it, "0.4.2") }
        }
    }

    @Test fun packageCertificateAndVersionMustMatch() {
        validateApk(current, next, "0.4.3")
        validateApk(current, next, null)
        listOf(next.copy(packageName = "other"),next.copy(signers = setOf("bad")),
            next.copy(signers = emptySet()),next.copy(code = 9),next.copy(version = "0.4.2"),
            next.copy(version = "0.5.0")).forEach { reject { validateApk(current, it, "0.4.3") } }
    }

    @Test fun requireUniqueChecksum() {
        assertEquals(digest,releaseHash("$digest  $name\n",name))
        reject { releaseHash("$digest $name\n$digest $name",name) }
        reject { releaseHash("$digest other.apk",name) }
        reject { releaseHash("123 $name",name) }
    }

    @Test fun rejectTruncatedTamperedAndOversized() {
        fun copy(text: String, length: Long) = runBlocking {
            streamApk(text.byteInputStream(),ByteArrayOutputStream(),digest,length) { _,_ -> }
        }
        assertEquals(digest,copy("abc",-1L))
        reject { copy("abc",4) }
        reject { copy("bad",3) }
        reject { copy("",0) }
        reject { copy("abc",105_000_000) }
    }

    private class Stub(
        url: URL,
        val body: String,
        val redirect: String? = null,
        val status: Int = if (redirect == null) 200 else 302
    ) : HttpsURLConnection(url) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getHeaderField(name: String?) = if (name == "Location") redirect else null
        override fun getInputStream() = body.byteInputStream()
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }

    @Test fun anonymousStableDownload() = runBlocking {
        val requests = mutableListOf<Stub>()
        val client = ReleaseClient { url ->
            when {
                url.host == "api.github.com" -> Stub(url,release.replace("[]","""[{"name":"$name"},{"name":"SHA256SUMS.txt"}]"""))
                url.path.endsWith(".txt") -> Stub(url,"$digest  $name")
                url.host == "github.com" -> Stub(url,"","https://release-assets.githubusercontent.com/asset")
                else -> Stub(url,"abc")
            }.also { requests.add(it) }
        }
        val info = checkNotNull(client.check("0.4.2"))
        assertNull(info.commit)
        assertEquals(digest,client.download(info,ByteArrayOutputStream()) { _,_ -> })
        assertEquals("https://api.github.com/repos/$UPDATE_REPO/releases/latest", requests.first().url.toString())
        assertEquals("$RELEASE_PAGE/download/v0.4.3/$name",requests[2].url.toString())
        assertTrue(requests.all { !it.instanceFollowRedirects && it.getRequestProperty("Authorization") == null })
    }

    @Test fun pinnedCommitDownload() = runBlocking {
        val client = ReleaseClient { url ->
            assertTrue(url.toString().startsWith("https://raw.githubusercontent.com/$UPDATE_REPO/$commit/artifacts/"))
            Stub(url, if (url.path.endsWith(".txt")) "$digest  $name" else "abc")
        }
        assertEquals(digest,client.download(newestRelease(release,"0.4.2")!!,ByteArrayOutputStream()) { _,_ -> })
    }

    @Test fun fallbackToWebRedirectWhenApiRateLimitedUpToDate() = runBlocking {
        val requests = mutableListOf<URL>()
        val client = ReleaseClient { url ->
            requests.add(url)
            when (url.host) {
                "api.github.com" -> Stub(url, "", status = 403)
                "github.com" -> Stub(url, "", redirect = "$RELEASE_PAGE/tag/v0.5.0")
                else -> error("unexpected $url")
            }
        }
        assertNull(client.check("0.5.0"))
        assertEquals(
            listOf(
                "https://api.github.com/repos/$UPDATE_REPO/releases/latest",
                "$RELEASE_PAGE/latest"
            ),
            requests.map(URL::toString)
        )
    }

    @Test fun fallbackToWebRedirectAndTagArtifactDownload() = runBlocking {
        val requests = mutableListOf<URL>()
        val vName = "HealthLink-0.6.0.apk"
        val client = ReleaseClient { url ->
            requests.add(url)
            when {
                url.host == "api.github.com" -> Stub(url, "", status = 429)
                url.toString() == "$RELEASE_PAGE/latest" -> Stub(url, "", redirect = "$RELEASE_PAGE/tag/v0.6.0")
                url.toString() == "$RELEASE_PAGE/download/v0.6.0/SHA256SUMS.txt" -> Stub(url, "", status = 404)
                url.toString() == "https://raw.githubusercontent.com/$UPDATE_REPO/v0.6.0/artifacts/SHA256SUMS.txt" ->
                    Stub(url, "$digest  $vName\n")
                url.toString() == "https://raw.githubusercontent.com/$UPDATE_REPO/v0.6.0/artifacts/$vName" ->
                    Stub(url, "abc")
                else -> error("unexpected $url")
            }
        }
        val info = checkNotNull(client.check("0.5.0"))
        assertEquals("0.6.0", info.version)
        assertTrue(info.fromTag)
        assertNull(info.commit)
        assertEquals(digest, client.download(info, ByteArrayOutputStream()) { _, _ -> })
        assertTrue(requests.any { it.toString() == "https://raw.githubusercontent.com/$UPDATE_REPO/v0.6.0/artifacts/$vName" })
    }

    @Test fun fallbackRejectsUnsafeOrNonStableRedirect() {
        val badLocations = listOf(
            "http://github.com/$UPDATE_REPO/releases/tag/v0.6.0",
            "https://evil.example/$UPDATE_REPO/releases/tag/v0.6.0",
            "https://github.com/$UPDATE_REPO/releases",
            "https://github.com/$UPDATE_REPO/releases/tag/v0.6.0-beta",
            "https://github.com/other/repo/releases/tag/v0.6.0"
        )
        for (loc in badLocations) {
            reject { newestReleaseFromRedirect(loc, "0.5.0") }
        }
    }

    @Test fun blockRedirects() {
        for (url in listOf("http://github.com/f", "https://github.com.test/f","https://github.com:8080/f")) {
            var requests = 0
            reject { runBlocking { ReleaseClient { requests++; Stub(it,"",url) }.check("0.4.2") } }
            assertEquals(1,requests)
        }
    }
}
