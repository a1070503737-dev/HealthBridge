package com.personal.healthbridge

import android.content.Context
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

    fun save(target: ChatTarget, token: String) {
        if (!validToken(token)) throw CoachError("请填写 API 密钥，不含 Bearer 前缀或空格。")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(target.binding())
        val encrypted = cipher.doFinal(token.toByteArray())
        if (!prefs.edit().putString("endpoint", target.endpoint).putString("model", target.model)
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

    fun clear() {
        if (!prefs.edit().clear().commit()) throw CoachError("无法清除配置。")
        store().deleteEntry(alias)
    }
}
