package com.example.guardband.data.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * An emergency contact associated with a user.
 *
 * Mirrors one record under `users/{uid}/emergency_contacts/{id}`. The field
 * names match the database's, so the repository stores and reads them without
 * a translation step.
 *
 * Every property defaults, because the Realtime Database SDK needs a no-arg
 * constructor to deserialize a snapshot.
 *
 * [Parcelable] only so the sign-up wizard can carry staged contacts between
 * its steps as an Intent extra; nothing is written until the final submit.
 * The extras address components inside this app, and neither the phone nor the
 * name is ever logged.
 *
 * @param id           The record's key. Assigned by the repository on add, and
 *                     empty on a contact that has not been saved yet.
 * @param name         Contact's display name.
 * @param phone        Phone number, `+639XXXXXXXXX` for everything stored since
 *                     2026-12-09 ([SafetyContactRules][com.example.guardband.data.repository.SafetyContactRules]);
 *                     an older record may hold another E.164 number. Never
 *                     logged: it is a third party's personal data.
 * @param relationship Read from older records only, and never shown. Nothing
 *                     writes it since 2026-12-09 (the Safety tab's filter chips,
 *                     its only use, are gone), and the next rewrite of the list
 *                     drops it. The old sign-up's write still takes it.
 *
 * The Emergency star (`isEmergency`, stored as `emergency`) was removed on
 * 2026-12-09: every contact is texted alike, so a star would mislead.
 */
@Parcelize
data class EmergencyContact(
    val id: String = "",
    val name: String = "",
    val phone: String = "",
    val relationship: String = ""
) : Parcelable
