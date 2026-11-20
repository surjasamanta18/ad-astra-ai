package com.astra.agent.core

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SecureCredentialStoreTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val store = SecureCredentialStore(context)

    @Test fun savesAndReadsCredential() {
        store.clear()
        store.save("provider-test", "secret-value")
        assertEquals("secret-value", store.read("provider-test"))
        store.clear()
    }

    @Test fun missingCredentialReturnsNull() {
        store.clear()
        assertNull(store.read("missing"))
    }

    @Test fun deleteAndClearRemoveCredentials() {
        store.save("first", "one")
        store.save("second", "two")
        store.delete("first")
        assertNull(store.read("first"))
        assertEquals("two", store.read("second"))
        store.clear()
        assertNull(store.read("second"))
    }

    @Test fun rejectsInvalidInputs() {
        assertTrue(runCatching { store.save(" ", "key") }.isFailure)
        assertTrue(runCatching { store.save("id", " ") }.isFailure)
        assertTrue(runCatching { store.read(" ") }.isFailure)
        assertTrue(runCatching { store.delete(" ") }.isFailure)
    }
}
