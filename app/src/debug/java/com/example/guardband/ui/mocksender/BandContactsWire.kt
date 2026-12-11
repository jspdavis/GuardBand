package com.example.guardband.ui.mocksender

import com.example.guardband.data.repository.BandContactsCopy
import com.example.guardband.data.repository.SafetyContactRules
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads the band's copy of its contacts, `devices/{id}/contacts`, as the
 * REST API returns it, the way the firmware must (2026-12-09).
 *
 * The app writes `{ updatedAt, wearerName?, list?: { "0": {name, phone}, … } }`
 * (`BandContactsCopy.toWire`). Two things the reader must expect:
 * - **The REST API returns `list` as a JSON array**, because its keys are
 *   `0`, `1`, `2`. An array, an object, and an array with `null` holes are
 *   all read.
 * - **The copy comes from a database, so it is checked again** even though
 *   the rules check it on write: an entry past the third, a number that is
 *   not `+639` and nine digits, a missing or over-long name, or a repeated
 *   number is skipped and noted ([Copy.skipped]), never a crash.
 *
 * A note names the entry's position and the reason only, never a name or a
 * number, so it may go to Logcat.
 */
object BandContactsWire {

    /** One person the band texts. */
    data class Recipient(val name: String, val phone: String)

    /**
     * A copy that is there. [recipients] is in list order, at most three;
     * empty when the owner has no contacts (no `list`) or none was usable.
     * [listPresent] tells those two apart.
     */
    data class Copy(
        val updatedAt: Long?,
        val wearerName: String?,
        val recipients: List<Recipient>,
        val listPresent: Boolean,
        val skipped: List<String>
    )

    /**
     * The copy in [body], or null when the node is absent (the body `null`,
     * or nothing). Throws [IllegalArgumentException] when the body is not
     * JSON or not an object, so the caller keeps what it had.
     */
    fun parse(body: String?): Copy? {
        val trimmed = body?.trim()
        if (trimmed.isNullOrEmpty() || trimmed == "null") return null
        val root = try {
            JSONObject(trimmed)
        } catch (e: org.json.JSONException) {
            throw IllegalArgumentException("the contacts copy is not a JSON object")
        }

        val skipped = mutableListOf<String>()

        val updatedAt = root.opt(BandContactsCopy.FIELD_UPDATED_AT).let { (it as? Number)?.toLong() }
        if (updatedAt == null) skipped += "updatedAt missing or not a number"

        val wearerName = when (val raw = root.opt(BandContactsCopy.FIELD_WEARER_NAME)) {
            null, JSONObject.NULL -> null
            is String -> raw.trim().takeIf { it.isNotEmpty() && it.length <= BandContactsCopy.MAX_WEARER_NAME_LENGTH }
                .also { if (it == null) skipped += "wearerName empty or too long: the fallback name is used" }
            else -> null.also { skipped += "wearerName not text: the fallback name is used" }
        }

        val rawList = root.opt(BandContactsCopy.FIELD_LIST)
        val listPresent = rawList != null && rawList != JSONObject.NULL
        val entries: List<Pair<Int, Any?>> = when (rawList) {
            null, JSONObject.NULL -> emptyList()
            is JSONArray -> List(rawList.length()) { it to rawList.opt(it) }
            is JSONObject -> rawList.keys().asSequence().mapNotNull { key ->
                val index = key.toIntOrNull()
                if (index == null) {
                    skipped += "list key that is not a number skipped"
                    null
                } else {
                    index to rawList.opt(key)
                }
            }.sortedBy { it.first }.toList()
            else -> emptyList<Pair<Int, Any?>>().also { skipped += "list is not a list: no contacts used" }
        }

        val recipients = mutableListOf<Recipient>()
        val numbers = mutableSetOf<String>()
        for ((index, value) in entries) {
            if (value == null || value == JSONObject.NULL) continue
            val position = "list entry $index"
            if (recipients.size >= SafetyContactRules.MAX_CONTACTS || index !in 0 until SafetyContactRules.MAX_CONTACTS) {
                skipped += "$position skipped: more than ${SafetyContactRules.MAX_CONTACTS}"
                continue
            }
            val item = value as? JSONObject
            if (item == null) {
                skipped += "$position skipped: not an object"
                continue
            }
            val name = (item.opt(BandContactsCopy.FIELD_NAME) as? String)?.trim()
            val phone = item.opt(BandContactsCopy.FIELD_PHONE) as? String
            when {
                phone == null || !STORED_PH_MOBILE.matches(phone) ->
                    skipped += "$position skipped: not a +639 mobile number"
                name.isNullOrEmpty() || name.length > SafetyContactRules.MAX_NAME_LENGTH ->
                    skipped += "$position skipped: name missing or too long"
                phone in numbers ->
                    skipped += "$position skipped: same number as an earlier entry"
                else -> {
                    recipients += Recipient(name, phone)
                    numbers += phone
                }
            }
        }

        return Copy(updatedAt, wearerName, recipients, listPresent, skipped)
    }

    /** The one stored form the rules accept (`RTDBS-RULES.md`, `list/$index/phone`). */
    private val STORED_PH_MOBILE = Regex("^\\+639[0-9]{9}$")
}
