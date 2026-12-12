package com.x1npar1.yasar.data.secure

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.x1npar1.yasar.core.log.SecretMasker
import com.x1npar1.yasar.core.log.YasarLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class ApiKeyType(val prefKey: String) { GEMINI("gemini_api_key"), NVIDIA("nvidia_api_key") }

/** Abstraction so unit tests and the eval runner can inject keys without Android Keystore. */
interface KeyStore {
    fun get(type: ApiKeyType): String?

    fun set(
        type: ApiKeyType,
        value: String?,
    )

    val changes: StateFlow<Int>
}

/**
 * API keys encrypted with an AES-256-GCM master key held in Android Keystore (prompt §2.2).
 * The prefs file is excluded from backups (see app data_extraction_rules.xml) and values are
 * registered with [SecretMasker] so they can never appear in logs.
 */
@Singleton
class SecureKeyStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : KeyStore {
        private val prefs: SharedPreferences by lazy { open() }
        private val counter = MutableStateFlow(0)
        override val changes: StateFlow<Int> = counter.asStateFlow()

        private fun open(): SharedPreferences {
            val master = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            return try {
                create(master)
            } catch (e: java.security.GeneralSecurityException) {
                // Keystore entry lost (e.g. restored device): wipe and recreate rather than crash.
                YasarLog.w("KeyStore", "encrypted prefs unreadable, resetting", e)
                context.deleteSharedPreferences(FILE)
                create(master)
            }
        }

        private fun create(master: MasterKey) =
            EncryptedSharedPreferences.create(
                context,
                FILE,
                master,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )

        override fun get(type: ApiKeyType): String? = prefs.getString(type.prefKey, null)?.takeIf { it.isNotBlank() }?.also(SecretMasker::register)

        override fun set(
            type: ApiKeyType,
            value: String?,
        ) {
            val clean = value?.trim()
            prefs.edit().apply {
                if (clean.isNullOrEmpty()) remove(type.prefKey) else putString(type.prefKey, clean)
            }.apply()
            clean?.let(SecretMasker::register)
            counter.value++
        }

        fun clearAll() {
            prefs.edit().clear().apply()
            counter.value++
        }

        private companion object {
            const val FILE = "yasar_secure_keys"
        }
    }
