package com.example.guardband.ui.mocksender

import android.content.SharedPreferences
import org.json.JSONObject

/**
 * The band's own copy of its contacts, kept on the phone that plays the band
 * (2026-12-09), so a panic texts them **even offline**, as the firmware
 * must: it keeps the last copy it read in flash and never waits for the
 * network before texting.
 *
 * Stored per band id (a new band id starts with nothing) in
 * SharedPreferences [PREFS_NAME]: the band id, when this phone last read the
 * copy ([State.syncedAt], the phone's clock), and the copy's body exactly as
 * the REST API returned it. The body is checked again by [BandContactsWire]
 * on **every** read, so a stored entry that is not valid is skipped there,
 * never used.
 *
 * Three states, and the screen says which:
 * - [State.NeverSynced]: no copy. Either this band id has never read one,
 *   or the database holds none (`devices/{id}/contacts` absent: not paired
 *   yet, or Delete account removed it). Nobody is texted.
 * - [State.Empty]: a copy with no one in it. The owner removed every
 *   contact (no `list`), or none was usable. Nobody is texted, and that is
 *   the owner's choice, not a sync problem.
 * - [State.Synced]: up to three people.
 *
 * A failed read leaves the cache as it was: the last copy stays in use.
 */
class BandContactsCache(
    private val prefs: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis
) {

    sealed class State {
        object NeverSynced : State()

        data class Empty(
            val syncedAt: Long,
            val updatedAt: Long?,
            /** True when the copy has no `list` at all: the owner removed everyone. */
            val ownerRemovedEveryone: Boolean,
            val skipped: List<String>
        ) : State()

        data class Synced(
            val syncedAt: Long,
            val updatedAt: Long?,
            val wearerName: String?,
            val recipients: List<BandContactsWire.Recipient>,
            val skipped: List<String>
        ) : State()
    }

    /**
     * Records what a read of `devices/{bandId}/contacts` returned: [body] is
     * the REST body, `null` for an absent node. A body that cannot be read
     * at all throws [IllegalArgumentException] and changes nothing.
     */
    fun store(bandId: String, body: String?) {
        if (BandContactsWire.parse(body) == null) {
            prefs.edit().remove(KEY).apply()
            return
        }
        val record = JSONObject()
            .put(FIELD_BAND, bandId)
            .put(FIELD_SYNCED_AT, clock())
            .put(FIELD_BODY, body)
        prefs.edit().putString(KEY, record.toString()).apply()
    }

    /** What a panic on [bandId] would use now. */
    fun state(bandId: String?): State {
        if (bandId == null) return State.NeverSynced
        val record = prefs.getString(KEY, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: return State.NeverSynced
        if (record.optString(FIELD_BAND) != bandId) return State.NeverSynced
        val syncedAt = record.optLong(FIELD_SYNCED_AT, 0L)
        val copy = runCatching { BandContactsWire.parse(record.optString(FIELD_BODY)) }.getOrNull()
            ?: return State.NeverSynced

        return if (copy.recipients.isEmpty()) {
            State.Empty(syncedAt, copy.updatedAt, ownerRemovedEveryone = !copy.listPresent, skipped = copy.skipped)
        } else {
            State.Synced(syncedAt, copy.updatedAt, copy.wearerName, copy.recipients, copy.skipped)
        }
    }

    /** Forgets the copy, as a new band id does. */
    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    companion object {
        const val PREFS_NAME = "mock_sender_band_contacts"

        private const val KEY = "copy"
        private const val FIELD_BAND = "bandId"
        private const val FIELD_SYNCED_AT = "syncedAt"
        private const val FIELD_BODY = "body"

        /**
         * One line for the screen: "Never synced", or "Synced N min ago" with
         * who is on the band. Never in Logcat: it is about the band, not a
         * person, but it sits next to the names on screen.
         */
        fun describe(state: State, now: Long): String = when (state) {
            State.NeverSynced -> "Never synced: no contacts on the band. A panic texts nobody."
            is State.Empty -> {
                val why = if (state.ownerRemovedEveryone) "the owner removed everyone" else "none of them is usable"
                "${ago(state.syncedAt, now)}: no contacts ($why). A panic texts nobody."
            }
            is State.Synced -> {
                val n = state.recipients.size
                "${ago(state.syncedAt, now)}: $n contact${if (n == 1) "" else "s"} on the band."
            }
        }

        private fun ago(syncedAt: Long, now: Long): String {
            val minutes = ((now - syncedAt).coerceAtLeast(0L)) / 60_000L
            return when {
                minutes < 1 -> "Synced just now"
                minutes < 120 -> "Synced $minutes min ago"
                else -> "Synced ${minutes / 60} h ago"
            }
        }
    }
}
