package com.example.guardband.ui.contacts

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.TextView
import com.example.guardband.R
import com.example.guardband.data.model.EmergencyContact
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText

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
     * The add/edit dialog: name, phone, and a relationship picked from fixed
     * options (stored as plain text, so older free-text values still load).
     * [contact] is null to add one. Save hands the three fields to [onSave]
     * as typed; the phone is normalised by the repository, never here.
     */
    fun showEditor(
        context: Context,
        contact: EmergencyContact?,
        onSave: (name: String, phone: String, relationship: String) -> Unit
    ) {
        val content = LayoutInflater.from(context).inflate(R.layout.dialog_contact_editor, null)

        val etName = content.findViewById<TextInputEditText>(R.id.contact_name_input)
        val etPhone = content.findViewById<TextInputEditText>(R.id.contact_phone_input)
        val acRelationship = content.findViewById<AutoCompleteTextView>(R.id.contact_relationship_input)

        val relationshipOptions = listOf(
            context.getString(R.string.contact_relationship_parent),
            context.getString(R.string.contact_relationship_sibling),
            context.getString(R.string.contact_relationship_relative),
            context.getString(R.string.contact_relationship_friend),
            context.getString(R.string.contact_relationship_partner),
            context.getString(R.string.contact_relationship_guardian),
            context.getString(R.string.contact_relationship_other),
        )
        acRelationship.setAdapter(
            ArrayAdapter(context, android.R.layout.simple_dropdown_item_1line, relationshipOptions)
        )

        etName.setText(contact?.name.orEmpty())
        etPhone.setText(contact?.phone.orEmpty())

        val storedRelationship = contact?.relationship.orEmpty()
        relationshipOptions.find { it.equals(storedRelationship, ignoreCase = true) }
            ?.let { acRelationship.setText(it, false) }

        content.findViewById<TextView>(R.id.tv_dialog_contact_title).setText(
            if (contact == null) R.string.dialog_contact_add_title else R.string.dialog_contact_edit_title
        )

        val dialog = MaterialAlertDialogBuilder(context).setView(content).create()

        content.findViewById<View>(R.id.btn_dialog_contact_cancel).setOnClickListener { dialog.dismiss() }
        content.findViewById<View>(R.id.btn_dialog_contact_save).setOnClickListener {
            onSave(etName.text.toString(), etPhone.text.toString(), acRelationship.text.toString())
            dialog.dismiss()
        }

        // Remove the default system window background overlay so the card's surface and geometry shine through
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        dialog.show()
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
