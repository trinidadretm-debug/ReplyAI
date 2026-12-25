package com.replyai.data.secure

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * API keys cifradas con una clave AES-256 del Android Keystore (EncryptedSharedPreferences).
 * Nunca salen del dispositivo salvo hacia el proveedor de IA correspondiente.
 */
@Singleton
class SecretStore @Inject constructor(@ApplicationContext context: Context) {

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "replyai_secrets",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun apiKey(providerId: String): String? = prefs.getString("key_$providerId", null)?.takeIf { it.isNotBlank() }

    fun setApiKey(providerId: String, key: String) {
        prefs.edit().putString("key_$providerId", key.trim()).apply()
    }

    fun removeApiKey(providerId: String) {
        prefs.edit().remove("key_$providerId").apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}
