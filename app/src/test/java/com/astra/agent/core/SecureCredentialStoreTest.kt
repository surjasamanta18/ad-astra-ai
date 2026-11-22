package com.astra.agent.core

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test

class SecureCredentialStoreTest {
    private val prefs = FakeSharedPreferences()
    private val store = SecureCredentialStore(prefs)

    @Test fun missingCredentialReturnsNull() {
        store.clear()
        assertNull(store.read("missing"))
    }

    @Test fun clearAndDeleteAreSafeForEmptyStore() {
        store.clear()
        store.delete("first")
        store.clear()
        assertNull(store.read("first"))
    }

    @Test fun rejectsInvalidInputs() {
        assertTrue(runCatching { store.save(" ", "key") }.isFailure)
        assertTrue(runCatching { store.save("id", " ") }.isFailure)
        assertTrue(runCatching { store.read(" ") }.isFailure)
        assertTrue(runCatching { store.delete(" ") }.isFailure)
    }

    @Test fun rejectsMalformedStoredCredentialWithoutTouchingKeystore() {
        prefs.edit().putString("provider", "not-an-encrypted-payload").apply()

        assertTrue(runCatching { store.read("provider") }.isFailure)
    }

    @Test fun deleteAndClearOnlyChangeTheRequestedStore() {
        prefs.edit()
            .putString("keep", "value")
            .putString("remove", "value")
            .apply()

        store.delete("remove")
        assertNull(prefs.getString("remove", null))
        assertEquals("value", prefs.getString("keep", null))

        store.clear()
        assertEquals(emptyMap<String, *>(), prefs.all)
    }

    /**
     * Android Keystore encryption round-trip coverage must be performed on a real
     * Android device or emulator rather than substituting a host runtime.
     */

    private class FakeSharedPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String?, defValue: String?): String? =
            values[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? MutableSet<String>) ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            values[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = FakeEditor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        private inner class FakeEditor : SharedPreferences.Editor {
            private val removals = mutableSetOf<String>()
            private val updates = mutableMapOf<String, Any?>()

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                key?.let { updates[it] = value }
                return this
            }
            override fun putStringSet(
                key: String?,
                values: MutableSet<String>?
            ): SharedPreferences.Editor {
                key?.let { updates[it] = values }
                return this
            }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                key?.let { updates[it] = value }
                return this
            }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                key?.let { updates[it] = value }
                return this
            }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                key?.let { updates[it] = value }
                return this
            }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                key?.let { updates[it] = value }
                return this
            }
            override fun remove(key: String?): SharedPreferences.Editor {
                key?.let { removals += it }
                return this
            }
            override fun clear(): SharedPreferences.Editor {
                removals += values.keys
                return this
            }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                removals.forEach(values::remove)
                values.putAll(updates)
            }
        }
    }
}
