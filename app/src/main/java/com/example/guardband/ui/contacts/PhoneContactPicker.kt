package com.example.guardband.ui.contacts

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.result.contract.ActivityResultContract

/**
 * The system contact picker, for one phone number (2026-12-09).
 *
 * **No permission, no `<queries>`.** `ACTION_PICK` on the phone-number table
 * opens the contacts app, the user taps one number, and the result URI comes
 * with a temporary read grant for that one row only. That is why this needs
 * neither `READ_CONTACTS` (the app never reads the address book) nor a
 * package-visibility entry (launching an implicit intent needs none; a
 * phone without a picker throws `ActivityNotFoundException`, which the
 * caller turns into a message).
 *
 * **Only the name and the number are kept.** [read] returns those two and
 * nothing else; the URI and the contact's id are dropped here and never
 * stored, logged or passed on.
 */
object PhoneContactPicker {

    /** What the user picked: the contact's display name and the number they tapped. */
    data class Picked(val name: String?, val phone: String?)

    /** Launches the picker; the result is the picked row's URI, or null when the user backed out. */
    class Contract : ActivityResultContract<Unit, Uri?>() {
        override fun createIntent(context: Context, input: Unit): Intent =
            Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)

        override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
            if (resultCode == android.app.Activity.RESULT_OK) intent?.data else null
    }

    /**
     * Reads the name and number of the picked row, or null when it cannot be
     * read (the grant was refused, the row went away). Main-thread safe in
     * practice: one row, two columns, from the contacts provider.
     */
    fun read(resolver: ContentResolver, uri: Uri): Picked? = try {
        resolver.query(
            uri,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null, null, null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            Picked(name = cursor.getString(0), phone = cursor.getString(1))
        }
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}
