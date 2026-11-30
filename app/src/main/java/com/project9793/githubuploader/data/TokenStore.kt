package com.project9793.githubuploader.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stores the personal access token, encrypted with a key held in the Android keystore.
 * Falls back to private preferences only if the keystore is unavailable on the device.
 */
class TokenStore(context: Context) {

    private val prefs: SharedPreferences = createPrefs(context.applicationContext)

    var token: String
        get() = prefs.getString(KEY_TOKEN, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_TOKEN, value).apply()
        }

    val isSignedIn: Boolean
        get() = token.isNotBlank()

    fun clear() {
        prefs.edit().remove(KEY_TOKEN).apply()
    }

    private fun createPrefs(context: Context): SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "github_uploader_secure",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        context.getSharedPreferences("github_uploader_plain", Context.MODE_PRIVATE)
    }

    private companion object {
        const val KEY_TOKEN = "github_token"
    }
}
