package com.example.guardband.ui.mocksender

import android.content.Context
import org.robolectric.RuntimeEnvironment
import com.example.guardband.ui.mocksender.BandContactsCache.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The band's cached copy: "never synced", synced, and empty are three
 * states, a failed read keeps the copy, and a stored entry is checked again
 * on every read. Robolectric, for SharedPreferences and `org.json`.
 */
@RunWith(RobolectricTestRunner::class)
class BandContactsCacheTest {

    private var now = 1_765_260_000_000L
    private lateinit var cache: BandContactsCache
    private val prefs by lazy {
        RuntimeEnvironment.getApplication()
            .getSharedPreferences(BandContactsCache.PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val two = """{"updatedAt":5,"wearerName":"Ana","list":[
        {"name":"Ben","phone":"+639171234562"},{"name":"Cal","phone":"+639171234563"}]}"""

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
        cache = BandContactsCache(prefs) { now }
    }

    @Test
    fun `nothing read yet is never synced`() {
        assertEquals(State.NeverSynced, cache.state("bandA"))
        assertEquals(State.NeverSynced, cache.state(null))
    }

    @Test
    fun `a copy with people in it is synced, with its time`() {
        cache.store("bandA", two)

        val state = cache.state("bandA") as State.Synced
        assertEquals(now, state.syncedAt)
        assertEquals(5L, state.updatedAt)
        assertEquals("Ana", state.wearerName)
        assertEquals(listOf("+639171234562", "+639171234563"), state.recipients.map { it.phone })
    }

    @Test
    fun `a copy with no list is its own state, not never synced`() {
        cache.store("bandA", """{"updatedAt":7,"wearerName":"Ana"}""")

        val state = cache.state("bandA") as State.Empty
        assertTrue(state.ownerRemovedEveryone)
        assertEquals(now, state.syncedAt)
    }

    @Test
    fun `an absent node clears the copy`() {
        cache.store("bandA", two)
        cache.store("bandA", null)

        assertEquals(State.NeverSynced, cache.state("bandA"))
    }

    @Test
    fun `another band id has no copy`() {
        cache.store("bandA", two)

        assertEquals(State.NeverSynced, cache.state("bandB"))
    }

    @Test
    fun `an unreadable body changes nothing, so the last copy stays in use`() {
        cache.store("bandA", two)
        now += 60_000L

        runCatching { cache.store("bandA", "not json") }

        val state = cache.state("bandA") as State.Synced
        assertEquals(2, state.recipients.size)
        assertEquals(now - 60_000L, state.syncedAt)
    }

    @Test
    fun `a stored entry that is not valid is skipped on every read`() {
        // Written straight into the preferences, as a tampered or older cache would be.
        prefs.edit().putString(
            "copy",
            """{"bandId":"bandA","syncedAt":1,"body":"{\"updatedAt\":1,\"list\":[{\"name\":\"Lan\",\"phone\":\"+6322345678\"},{\"name\":\"Ben\",\"phone\":\"+639171234562\"},{\"name\":\"Cal\",\"phone\":\"+639171234563\"},{\"name\":\"Dee\",\"phone\":\"+639171234564\"}]}"}"""
        ).commit()

        val state = cache.state("bandA") as State.Synced
        assertEquals(listOf("Ben", "Cal"), state.recipients.map { it.name })
        assertEquals(2, state.skipped.size)
    }

    @Test
    fun `clear forgets the copy`() {
        cache.store("bandA", two)
        cache.clear()

        assertEquals(State.NeverSynced, cache.state("bandA"))
    }

    // ── The screen's line ─────────────────────────────────────────────────────

    @Test
    fun `the line says never synced, synced N min ago, or that the owner removed everyone`() {
        assertEquals(
            "Never synced: no contacts on the band. A panic texts nobody.",
            BandContactsCache.describe(State.NeverSynced, now)
        )

        cache.store("bandA", two)
        val synced = cache.state("bandA")
        assertEquals("Synced just now: 2 contacts on the band.", BandContactsCache.describe(synced, now + 30_000L))
        assertEquals("Synced 5 min ago: 2 contacts on the band.", BandContactsCache.describe(synced, now + 5 * 60_000L))
        assertEquals("Synced 3 h ago: 2 contacts on the band.", BandContactsCache.describe(synced, now + 180 * 60_000L))

        cache.store("bandA", """{"updatedAt":7}""")
        assertEquals(
            "Synced 1 min ago: no contacts (the owner removed everyone). A panic texts nobody.",
            BandContactsCache.describe(cache.state("bandA"), now + 60_000L)
        )
    }
}
