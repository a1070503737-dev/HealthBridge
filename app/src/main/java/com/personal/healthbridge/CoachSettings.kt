package com.personal.healthbridge

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// We need the Boolean result of commit(). The KTX edit helper returns Unit.
@android.annotation.SuppressLint("UseKtx")
internal class CoachSettings(context: Context) {
    private val prefs = context.getSharedPreferences("coach", Context.MODE_PRIVATE)
    private val alias = "com.personal.healthbridge.coach.v1"
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(create: Boolean): SecretKey {
        (store().getKey(alias, null) as? SecretKey)?.let { return it }
        if (!create) throw CoachError("安全密钥已失效，请重新配置接口。")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun target(): ChatTarget? {
        val endpoint = prefs.getString("endpoint", null) ?: return null
        return ChatTarget.parse(endpoint, prefs.getString("model", null).orEmpty())
    }

    // Bind ciphertext to the exact confirmed recipient. Editing the endpoint requires a new key.
    private fun ChatTarget.binding() = "$endpoint\n$model".toByteArray()

    fun save(target: ChatTarget, token: String) = synchronized(lock) {
        if (!validToken(token)) throw CoachError("请填写 API 密钥，不含 Bearer 前缀或空格。")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(target.binding())
        val encrypted = cipher.doFinal(token.toByteArray())
        if (!prefs.edit().clear().putString("endpoint", target.endpoint).putString("model", target.model)
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("secret", Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit())
            throw CoachError("无法保存配置。")
    }

    fun token(target: ChatTarget): String {
        if (target != target()) throw CoachError("配置已变更，请重新预览。")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = Base64.decode(prefs.getString("iv", ""), Base64.NO_WRAP)
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, iv))
        cipher.updateAAD(target.binding())
        return String(cipher.doFinal(Base64.decode(prefs.getString("secret", ""), Base64.NO_WRAP)), Charsets.UTF_8)
    }

    fun clear() = synchronized(lock) {
        if (!prefs.edit().clear().commit()) throw CoachError("无法清除配置。")
        store().deleteEntry(alias)
    }
    // Only the latest reply and the explicitly approved schedule are retained.
    // Separate AAD domains prevent substituting one encrypted value for another.
    private fun seal(name: String, value: String, recipient: ChatTarget): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(false))
        cipher.updateAAD(name.toByteArray() + recipient.binding())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
    }

    private fun unseal(name: String): String? {
        val encoded = prefs.getString(name, null) ?: return null
        val recipient = target() ?: return null
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(name.toByteArray() + recipient.binding())
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    private fun write(change: android.content.SharedPreferences.Editor.() -> Unit) {
        if (!prefs.edit().apply(change).commit()) throw CoachError("本机存储写入失败。")
    }

    fun plan(): AdvicePlan? = unseal("plan")?.let(AdvicePlan::decode)

    fun updates() = callbackFlow {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(Unit) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().map {
        try {
            BriefState(unseal("brief")?.let(Brief::decode), plan(), prefs.getString("notice", "").orEmpty())
        } catch (_: Exception) { BriefState(notice = "无法读取 AI 简报或计划，请检查接口配置。") }
    }.flowOn(Dispatchers.IO)

    fun setPlan(plan: AdvicePlan?, recipient: ChatTarget? = null) = synchronized(lock) {
        if (plan != null && recipient != target()) throw CoachError("接口已变更，请重新确认。")
        val sealed = if (plan == null) null else seal("plan", plan.encode(), requireNotNull(recipient))
        write {
            putString("plan", sealed)
            putString("job", plan?.id)
            remove("slot")
            remove("notice")
        }
    }

    fun active(id: String) = prefs.getString("job", null) == id

    fun claim(id: String, slot: Long, morningDay: Long?): Boolean = synchronized(lock) {
        if (!maySendSlot(prefs.getString("job", null), id, prefs.getLong("slot", 0), slot)) return false
        // Keep the day guard when the user adjusts the time of an existing plan.
        if (morningAlreadyAttempted(prefs.getLong("morning_day", Long.MIN_VALUE), morningDay)) {
            write { putString("notice", "今天已尝试生成晨报，未重复发送。") }
            return false
        }
        // Claim before sending. Never rebill the same scheduled slot after a process restart.
        write {
            putLong("slot", slot)
            if (morningDay != null) putLong("morning_day", morningDay)
            putString("notice", "正在生成定时简报")
        }
        true
    }

    fun notice(id: String, reason: String) = synchronized(lock) {
        if (active(id)) write { putString("notice", reason) }
    }

    fun saveBrief(brief: Brief, recipient: ChatTarget, job: String? = null) = synchronized(lock) {
        if (recipient != target() || (job != null && !active(job))) return@synchronized
        val encrypted = seal("brief", brief.encode(), recipient)
        write {
            putString("brief", encrypted)
            if (job != null) remove("notice")
        }
    }

    fun eraseBrief() = synchronized(lock) { write { remove("brief") } }

    private companion object { val lock = Any() }
}
