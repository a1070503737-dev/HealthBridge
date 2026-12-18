package com.personal.healthbridge

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.Metadata
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URL
import java.security.cert.Certificate
import java.time.LocalDate
import javax.net.ssl.HttpsURLConnection

class AdviceTest {
    private val target = ChatTarget.parse("https://example.org/v1/", "provider/model")
    private val date = LocalDate.of(2026, 2, 1)
    private val day = date.dayRange()
    private val t = day.start
    private val meta = Metadata.unknownRecordingMethod(clientRecordId = "private-id", clientRecordVersion = 1)
    private val preview = AdvicePreview("本次数据", listOf("本地错误"), setOf(Metric.STEPS))

    @Test fun acceptsOriginsPrefixesAndFullEndpoints() {
        assertEquals("https://example.org/v1/chat/completions", target.endpoint)
        assertEquals(target, ChatTarget.parse("https://example.org",target.model))
        assertEquals(target, ChatTarget.parse(target.endpoint, target.model))
        assertEquals("https://example.org:8443/custom/chat/completions",
            ChatTarget.parse("https://example.org:8443/custom/", "example").endpoint)
    }

    @Test fun rejectsInsecureOrAmbiguousEndpointsAndHeaderInjection() {
        listOf("http://example.org", "https://user:pass@example.org/v1", "https://example.org/v1?key=x",
            "https://example.org/v1#x", "https://example.org/v1/responses", "https:///v1",
            "https://example.org/a/../b").forEach {
            assertThrows(CoachError::class.java) { ChatTarget.parse(it, "m") }
        }
        assertFalse(validToken("key\r\nheader"))
        assertFalse(validToken("Bearer token"))
        assertThrows(CoachError::class.java) { ChatTarget.parse("https://example.org", " ") }
    }

    @Test fun exerciseSummaryUsesOnlyKnownCategories() {
        val workout = ExerciseSessionRecord(t,t.offset,t.plusSeconds(600),t.offset,meta,
            ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT, title = "private-title")
        assertEquals("其他运动 1 次，共 10 分钟",dailyValue(Metric.EXERCISE,day,listOf(workout)))
    }

    @Test fun sevenCompleteDaysEndYesterday() {
        val days = analysisDays(date, AdviceRange.WEEK)
        assertEquals(7, days.size)
        assertEquals(date.minusDays(7), days.first())
        assertEquals(date.minusDays(1), days.last())
        assertEquals(listOf(date), analysisDays(date, AdviceRange.TODAY))
    }

    @Test fun skipsDeniedAndFailedTypesWithoutIncludingDiagnosticOrIdentifiers() = runBlocking {
        val asked = mutableListOf<Metric>()
        val allowed = listOf(Metric.STEPS, Metric.EXERCISE, Metric.HEART)
            .map { HealthPermission.getReadPermission(it.target) }.toSet()
        val result = buildAdvicePreview(date, AdviceRange.TODAY, setOf(Metric.STEPS,Metric.WEIGHT,Metric.EXERCISE,Metric.HEART),
            Goal.HEALTH, "忌口", allowed) { type, _ ->
            asked += type
            when (type) {
                Metric.STEPS -> listOf(StepsRecord(t,t.offset,t.plusSeconds(60),t.offset,125,meta))
                Metric.EXERCISE -> listOf(ExerciseSessionRecord(t,t.offset,t.plusSeconds(120),t.offset,
                    meta, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, title = "private-title"))
                else -> error("private-error")
            }
        }
        assertFalse(Metric.WEIGHT in asked)
        assertEquals(2, result.skipped.size)
        assertEquals(setOf(Metric.STEPS, Metric.EXERCISE), result.included)
        val sent = payload(target, result)
        for (s in listOf("private-", "2026", "00:00", "未授权", "读取失败", "体重")) assertFalse(sent.contains(s))
        for (s in listOf("125", "2 分钟", "忌口")) assertTrue(sent.contains(s))
    }

    @Test fun aggregatesHeartAndAttributesCrossDaySleepByEnd() {
        val hr = HeartRateRecord(t,t.offset,t.plusSeconds(600),t.offset,listOf(HeartRateRecord.Sample(t, 61),
            HeartRateRecord.Sample(t.plusSeconds(30), 81)),meta)
        val value = dailyValue(Metric.HEART,day,listOf(hr))!!
        assertTrue(value.contains("71.0") && !value.contains("00:00"))
        val session = SleepSessionRecord(t.minusSeconds(3600), t.offset, t.plusSeconds(3600), t.offset, meta,
            stages = listOf(SleepSessionRecord.Stage(t.minusSeconds(1800),t,SleepSessionRecord.STAGE_TYPE_DEEP)))
        assertTrue(dailyValue(Metric.SLEEP, day, listOf(session))!!.contains("深睡 30 分钟"))
        assertNull(dailyValue(Metric.SLEEP, date.minusDays(1).dayRange(), listOf(session)))
    }

    @Test fun requestUsesExactPreviewOnlyAndRefusesNoData() {
        val messages = JsonParser.parseString(payload(target, preview)).asJsonObject.getAsJsonArray("messages")
        assertEquals(2, messages.size())
        assertEquals(preview.text, messages[1].asJsonObject.get("content").asString)
        assertFalse(messages.toString().contains("本地错误"))
        assertThrows(CoachError::class.java) { payload(target, preview.copy(included = emptySet())) }
        assertFalse(payload(target,null).contains("本次数据"))
        assertFalse(payload(target,null).contains("运动"))
    }

    private class Stub(url: URL, private val code: Int, val body: String): HttpsURLConnection(url) {
        val output = ByteArrayOutputStream()
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = code
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
        override fun getOutputStream() = output
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }

    @Test fun localTransportChecksPostAuthenticationAndResponse() = runBlocking {
        val stub = Stub(URL(target.endpoint),200,"""{"choices":[{"message":{"content":"建议"}}]}""")
        val response = ChatApi { stub }.request(target, "test-token", preview)
        assertEquals("建议", response)
        assertEquals("POST", stub.requestMethod)
        assertEquals("Bearer test-token", stub.getRequestProperty("Authorization"))
        assertEquals(payload(target,preview), stub.output.toString("UTF-8"))
        assertFalse(stub.instanceFollowRedirects)
        assertFalse(stub.useCaches)
        assertTrue(stub.closed)
    }

    @Test fun redirectsAndAuthErrorsDoNotExposeProviderBody() {
        for (code in listOf(302, 401, 429, 503)) {
            val stub = Stub(URL(target.endpoint),code,"private-error")
            val err = assertThrows(CoachError::class.java) {
                runBlocking { ChatApi { stub }.request(target, "test-token", null) }
            }
            assertTrue(err.hint.contains(code.toString()))
            assertFalse(err.hint.contains("private-error"))
            assertFalse(stub.instanceFollowRedirects)
            assertTrue(stub.closed)
        }
    }

    @Test fun malformedOrTruncatedResponsesFailClosed() {
        for (body in listOf("not-json", "{}", """{"choices":[{"message":{"content":""}}]}""",
            """{"choices":[{"message":{"content":"不完整"},"finish_reason":"length"}]}""")) {
            assertThrows(CoachError::class.java) { decodeAnswer(body) }
        }
    }
}
