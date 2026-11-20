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

    /**
     * Android Keystore is not consistently implemented by Robolectric.
     * Encryption round-trip coverage must be performed on a real Android device
     * or emulator rather than treating a host test as a substitute.
     */
}
