package com.example.guardband.ui.contacts

/**
 * A stored number as a row shows it (Stitch mockup, 2026-12-11): a Philippine
 * mobile, stored `+639171234567`, reads `+63 917 123 4567`. Anything else is
 * shown exactly as stored. Display only: what is stored and what the band
 * texts never change.
 */
object PhoneDisplay {

    private val PH_MOBILE = Regex("^\\+639\\d{9}$")

    fun format(stored: String): String {
        if (!PH_MOBILE.matches(stored)) return stored
        return "${stored.substring(0, 3)} ${stored.substring(3, 6)} ${stored.substring(6, 9)} ${stored.substring(9)}"
    }
}
