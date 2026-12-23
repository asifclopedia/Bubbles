package com.asif.bubbles

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class LocalVault(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context, "vault",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var apiKey: String
        get() = prefs.getString("gemini_key", "").orEmpty()
        set(value) { prefs.edit().putString("gemini_key", value.trim()).apply() }

    fun hasPasswords() = prefs.all.keys.any { it.startsWith("pw:") }

    fun save(app: String, password: String) =
        prefs.edit().putString("pw:" + app.lowercase().replace(" ", ""), password).apply()

    fun find(query: String): String? {
        val q = query.lowercase().replace(" ", "")
        val key = prefs.all.keys.filter { it.startsWith("pw:") && it.length > 3 && it.drop(3) in q }
            .maxByOrNull { it.length } ?: return null
        return prefs.getString(key, null)
    }
}
