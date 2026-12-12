package com.example.guardband.ui.home

import android.content.Context
import com.example.guardband.ui.notifications.PanicKey
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The handled panics, per account, survive a new store (process death) and keep the newest only. */
@RunWith(RobolectricTestRunner::class)
class PanicNavStoreTest {

    private val prefs = RuntimeEnvironment.getApplication()
        .getSharedPreferences("panic_nav_test", Context.MODE_PRIVATE)

    @Test
    fun `a handled panic is still handled for a new store on the same file`() {
        SharedPreferencesPanicNavStore(prefs).markHandled("uid-1", PanicKey("band-a", 7))

        val again = SharedPreferencesPanicNavStore(prefs)
        assertTrue(again.isHandled("uid-1", PanicKey("band-a", 7)))
        assertFalse(again.isHandled("uid-1", PanicKey("band-a", 8)))
        assertFalse(again.isHandled("uid-1", PanicKey("band-b", 7)))
    }

    @Test
    fun `another account on the phone starts with nothing handled`() {
        val store = SharedPreferencesPanicNavStore(prefs)
        store.markHandled("uid-1", PanicKey("band-a", 7))

        assertFalse(store.isHandled("uid-2", PanicKey("band-a", 7)))
    }

    @Test
    fun `only the newest are kept`() {
        val store = SharedPreferencesPanicNavStore(prefs)
        (1L..(PanicNavStore.MAX_KEPT + 1).toLong()).forEach { store.markHandled("uid-1", PanicKey("band-a", it)) }

        assertFalse(store.isHandled("uid-1", PanicKey("band-a", 1)))
        assertTrue(store.isHandled("uid-1", PanicKey("band-a", 2)))
        assertTrue(store.isHandled("uid-1", PanicKey("band-a", (PanicNavStore.MAX_KEPT + 1).toLong())))
    }

    @Test
    fun `marking a panic again moves it to the newest end`() {
        val store = SharedPreferencesPanicNavStore(prefs)
        store.markHandled("uid-1", PanicKey("band-a", 1))
        (2L..PanicNavStore.MAX_KEPT.toLong()).forEach { store.markHandled("uid-1", PanicKey("band-a", it)) }
        store.markHandled("uid-1", PanicKey("band-a", 1))
        store.markHandled("uid-1", PanicKey("band-a", 99))

        assertTrue(store.isHandled("uid-1", PanicKey("band-a", 1)))
        assertFalse(store.isHandled("uid-1", PanicKey("band-a", 2)))
    }
}
