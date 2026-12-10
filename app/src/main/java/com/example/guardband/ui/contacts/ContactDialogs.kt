package com.example.guardband.ui.contacts

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.example.guardband.R
import com.example.guardband.data.model.EmergencyContact
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * The contact dialogs, shared by the Safety tab and onboarding's emergency
 * contacts step (2026-12-06), so there is **one** way to enter a contact:
 * `dialog_contact_editor.xml`, then the caller's ViewModel validates with
 * [ContactInput] and saves through `ContactRepository`.
 *
 * View only: each takes what the user typed or chose and hands it back; no
 * validation, wording or storage happens here.
 */
object ContactDialogs {

    /**
     * The add/edit dialog: a name and a phone number (no relationship since
     * 2026-12-09). [contact] is null for a blank new contact, a contact with
     * no id for a new one prefilled from the picker, and a stored contact to
     * edit it. Save hands both fields to [onSave] as typed; the phone is
     * normalised by the repository, never here.
     *
     * Under the number, the field shows what it will be stored as
     * ([ContactInput.storedFormOf]), or that only Philippine mobiles are
     * accepted, so the user sees the stored form before saving.
     */
    fun showEditor(
        context: Context,
        contact: EmergencyContact?,
        onSave: (name: String, phone: String) -> Unit
    ) {
        val content = LayoutInflater.from(context).inflate(R.layout.dialog_contact_editor, null)

        val etName = content.findViewById<TextInputEditText>(R.id.contact_name_input)
        val etPhone = content.findViewById<TextInputEditText>(R.id.contact_phone_input)
        val tilPhone = content.findViewById<TextInputLayout>(R.id.til_contact_phone_input)

        etPhone.doAfterTextChanged { tilPhone.helperText = phoneHelper(context, it?.toString().orEmpty()) }
        etName.setText(contact?.name.orEmpty())
        etPhone.setText(contact?.phone.orEmpty())
        tilPhone.helperText = phoneHelper(context, etPhone.text?.toString().orEmpty())

        val isNew = contact == null || contact.id.isBlank()
        content.findViewById<TextView>(R.id.tv_dialog_contact_title).setText(
            if (isNew) R.string.dialog_contact_add_title else R.string.dialog_contact_edit_title
        )

        val dialog = MaterialAlertDialogBuilder(context).setView(content).create()

        content.findViewById<View>(R.id.btn_dialog_contact_cancel).setOnClickListener { dialog.dismiss() }
        content.findViewById<View>(R.id.btn_dialog_contact_save).setOnClickListener {
            onSave(etName.text.toString(), etPhone.text.toString())
            dialog.dismiss()
        }

        // Remove the default system window background overlay so the card's surface and geometry shine through
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        dialog.show()
    }

    /**
     * Under a number field: what it will be stored as, or that only
     * Philippine mobiles are accepted. Also the Device tab's own-number
     * editor's (2026-12-10).
     */
    fun phoneHelper(context: Context, typed: String): String {
        if (typed.isBlank()) return context.getString(R.string.label_contact_phone_ph_only)
        val stored = ContactInput.storedFormOf(typed)
            ?: return context.getString(R.string.label_contact_phone_ph_only)
        return context.getString(R.string.label_contact_phone_saved_as, stored)
    }

    /** "Delete <name>?", Cancel or Delete; [onConfirm] runs only on Delete. */
    fun confirmDelete(context: Context, contact: EmergencyContact, onConfirm: () -> Unit) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.dialog_delete_contact_title)
            .setMessage(context.getString(R.string.dialog_delete_contact_message, contact.name))
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_delete) { _, _ -> onConfirm() }
            .show()
    }
}
