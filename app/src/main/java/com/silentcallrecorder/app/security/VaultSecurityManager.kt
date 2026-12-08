package com.silentcallrecorder.app.security

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest

class VaultSecurityManager(context: Context) {

    enum class LockType {
        NONE,
        PIN,
        PATTERN
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("silent_vault_prefs", Context.MODE_PRIVATE)

    fun getLockType(): LockType {
        val savedType = prefs.getString(KEY_LOCK_TYPE, LockType.NONE.name) ?: LockType.NONE.name
        return try {
            LockType.valueOf(savedType)
        } catch (_: IllegalArgumentException) {
            LockType.NONE
        }
    }

    fun isLockEnabled(): Boolean {
        return getLockType() != LockType.NONE && !prefs.getString(KEY_SECRET_HASH, null).isNullOrEmpty()
    }

    fun setPin(pin: String): Boolean {
        if (pin.length < 4) return false
        prefs.edit()
            .putString(KEY_LOCK_TYPE, LockType.PIN.name)
            .putString(KEY_SECRET_HASH, hashSecret(pin))
            .apply()
        return true
    }

    fun setPattern(patternSequence: String): Boolean {
        if (patternSequence.length < 4) return false
        prefs.edit()
            .putString(KEY_LOCK_TYPE, LockType.PATTERN.name)
            .putString(KEY_SECRET_HASH, hashSecret(patternSequence))
            .apply()
        return true
    }

    fun verifySecret(input: String): Boolean {
        val storedHash = prefs.getString(KEY_SECRET_HASH, null) ?: return false
        return hashSecret(input) == storedHash
    }

    fun disableLock() {
        prefs.edit()
            .putString(KEY_LOCK_TYPE, LockType.NONE.name)
            .remove(KEY_SECRET_HASH)
            .apply()
    }

    private fun hashSecret(raw: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val KEY_LOCK_TYPE = "lock_type"
        private const val KEY_SECRET_HASH = "secret_hash"
    }
}
