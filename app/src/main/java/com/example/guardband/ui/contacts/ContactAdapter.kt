package com.example.guardband.ui.contacts

import android.content.res.Resources
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.BandContactsCopy

/**
 * Contact rows for the Safety tab and onboarding (`item_contact.xml`).
 *
 * Each row is a name and a phone number, and, when the band does not text
 * that contact, one line saying why ([ContactRow.notTexted], 2026-12-09).
 * The Emergency star and its badge are gone with the relationship.
 *
 * A tap on the row edits it; the trash icon and a long-press delete it.
 * Onboarding's step shows the same rows with remove only: a null
 * [onEditClicked] makes the row inert.
 */
class ContactAdapter(
    private val onEditClicked: ((EmergencyContact) -> Unit)?,
    private val onDeleteClicked: (EmergencyContact) -> Unit,
    private val onItemLongClicked: ((EmergencyContact) -> Unit)? = null,
) : ListAdapter<ContactRow, ContactAdapter.ContactViewHolder>(ContactDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ContactViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_contact, parent, false)
        return ContactViewHolder(view)
    }

    override fun onBindViewHolder(holder: ContactViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ContactViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvName: TextView      = itemView.findViewById(R.id.tv_item_contact_name)
        private val tvPhone: TextView     = itemView.findViewById(R.id.tv_item_contact_phone)
        private val tvNotTexted: TextView = itemView.findViewById(R.id.tv_item_contact_not_texted)
        private val ibDelete: ImageButton = itemView.findViewById(R.id.ib_item_contact_delete)

        fun bind(row: ContactRow) {
            val contact = row.contact
            tvName.text = contact.name
            tvPhone.text = contact.phone

            val reason = row.notTexted
            tvNotTexted.visibility = if (reason == null) View.GONE else View.VISIBLE
            if (reason != null) tvNotTexted.setText(wordingOf(reason))

            ibDelete.setOnClickListener { onDeleteClicked(contact) }

            // Clicking anywhere on the contact card triggers the edit action
            if (onEditClicked != null) {
                itemView.setOnClickListener { onEditClicked.invoke(contact) }
            } else {
                itemView.setOnClickListener(null)
                itemView.isClickable = false
            }

            // Hold/long-click on the row triggers quick deletion dialog
            itemView.setOnLongClickListener {
                (onItemLongClicked ?: onDeleteClicked)(contact)
                true
            }
        }
    }

    private object ContactDiff : DiffUtil.ItemCallback<ContactRow>() {
        override fun areItemsTheSame(oldItem: ContactRow, newItem: ContactRow) =
            oldItem.contact.id == newItem.contact.id

        override fun areContentsTheSame(oldItem: ContactRow, newItem: ContactRow) =
            oldItem == newItem
    }

    companion object {
        /** The row's "Not texted: …" line for each reason. */
        @StringRes
        fun wordingOf(reason: BandContactsCopy.NotTexted): Int = when (reason) {
            BandContactsCopy.NotTexted.OVER_LIMIT -> R.string.label_contact_not_texted_over_limit
            BandContactsCopy.NotTexted.NOT_PH_MOBILE -> R.string.label_contact_not_texted_not_ph
            BandContactsCopy.NotTexted.DUPLICATE -> R.string.label_contact_not_texted_duplicate
            BandContactsCopy.NotTexted.NAME_INVALID -> R.string.label_contact_not_texted_name
        }

        /** The one line under the off add buttons (Safety tab and onboarding). */
        fun wordingOf(resources: Resources, block: AddBlock): String = when (block) {
            AddBlock.Full -> resources.getString(R.string.label_contacts_full)
            AddBlock.FullWithUntexted -> resources.getString(R.string.label_contacts_full_untexted)
            is AddBlock.OverCap ->
                resources.getQuantityString(R.plurals.label_contacts_over_cap, block.toRemove, block.toRemove)
        }
    }
}
