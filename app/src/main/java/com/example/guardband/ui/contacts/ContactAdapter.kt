package com.example.guardband.ui.contacts

import android.content.res.Resources
import android.view.LayoutInflater
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.TextView
import androidx.annotation.LayoutRes
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.BandContactsCopy

/**
 * Contact rows for the Safety tab and onboarding (`item_contact.xml`).
 *
 * Each row is initials, a name and a phone number (grouped for reading by
 * [PhoneDisplay], Stitch mockup 2026-12-11), and, when the band does not
 * text that contact, one line saying why ([ContactRow.notTexted],
 * 2026-12-09). The Emergency star and its badge are gone with the
 * relationship.
 *
 * A tap on the row edits it, a long-press deletes it, and the more button
 * opens a menu with both. Onboarding's step shows the same rows with remove
 * only: a null [onEditClicked] makes the row inert and leaves Edit out of
 * the menu.
 *
 * [layout] picks the row: `item_contact` (onboarding: one list card, a
 * hairline between rows, the more button) or `item_safety_contact` (the
 * Safety tab, Stitch safety_contacts 2026-12-12: a card per contact, no
 * more button). A layout without the divider or the more button simply has
 * none. The Safety tab passes no [onEditClicked] and opens its contact
 * dialog (Edit contact, Delete contact) from [onItemLongClicked]: **a hold,
 * not a tap** (the user's choice, 2026-12-12), and TalkBack offers it as
 * "Edit or delete".
 */
class ContactAdapter(
    private val onEditClicked: ((EmergencyContact) -> Unit)?,
    private val onDeleteClicked: (EmergencyContact) -> Unit,
    private val onItemLongClicked: ((EmergencyContact) -> Unit)? = null,
    @LayoutRes private val layout: Int = R.layout.item_contact,
) : ListAdapter<ContactRow, ContactAdapter.ContactViewHolder>(ContactDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ContactViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(layout, parent, false)
        return ContactViewHolder(view)
    }

    override fun onBindViewHolder(holder: ContactViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    /**
     * A row's divider depends on its position, which a diff does not rebind:
     * when the first row changes, the first two are bound again.
     */
    override fun onCurrentListChanged(previousList: List<ContactRow>, currentList: List<ContactRow>) {
        val firstChanged = previousList.firstOrNull()?.contact?.id != currentList.firstOrNull()?.contact?.id
        if (firstChanged && currentList.isNotEmpty()) notifyItemRangeChanged(0, minOf(2, currentList.size))
    }

    inner class ContactViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val divider: View?        = itemView.findViewById(R.id.v_item_contact_divider)
        private val tvInitials: TextView  = itemView.findViewById(R.id.tv_item_contact_initials)
        private val tvName: TextView      = itemView.findViewById(R.id.tv_item_contact_name)
        private val tvPhone: TextView     = itemView.findViewById(R.id.tv_item_contact_phone)
        private val tvNotTexted: TextView = itemView.findViewById(R.id.tv_item_contact_not_texted)
        private val ibMore: ImageButton?  = itemView.findViewById(R.id.ib_item_contact_more)

        fun bind(row: ContactRow) {
            val contact = row.contact
            // The hairline divides rows: none above the first.
            divider?.visibility = if (bindingAdapterPosition > 0) View.VISIBLE else View.GONE
            tvInitials.text = ContactNames.initials(contact.name)
            tvName.text = contact.name
            tvPhone.text = PhoneDisplay.format(contact.phone)

            val reason = row.notTexted
            tvNotTexted.visibility = if (reason == null) View.GONE else View.VISIBLE
            if (reason != null) tvNotTexted.setText(wordingOf(reason))

            ibMore?.contentDescription = itemView.context.getString(R.string.cd_contact_more, contact.name)
            ibMore?.setOnClickListener { showMenu(it, contact) }
            if (ibMore == null && onItemLongClicked != null) {
                // No more button: TalkBack names what holding the row does.
                ViewCompat.replaceAccessibilityAction(
                    itemView, AccessibilityActionCompat.ACTION_LONG_CLICK,
                    itemView.context.getString(R.string.cd_safety_contact_action), null
                )
            }

            // Clicking anywhere on the contact card triggers the edit action
            if (onEditClicked != null) {
                itemView.setOnClickListener { onEditClicked.invoke(contact) }
            } else {
                itemView.setOnClickListener(null)
                itemView.isClickable = false
            }

            // A hold: the caller's action (the Safety tab's contact dialog),
            // else the delete confirmation (onboarding).
            itemView.setOnLongClickListener {
                (onItemLongClicked ?: onDeleteClicked)(contact)
                true
            }
        }

        /** Edit (when the screen offers it) and Delete. */
        private fun showMenu(anchor: View, contact: EmergencyContact) {
            val menu = PopupMenu(anchor.context, anchor)
            if (onEditClicked != null) menu.menu.add(Menu.NONE, MENU_EDIT, Menu.NONE, R.string.cd_edit_contact)
            menu.menu.add(Menu.NONE, MENU_DELETE, Menu.NONE, R.string.cd_delete_contact)
            menu.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_EDIT -> onEditClicked?.invoke(contact)
                    MENU_DELETE -> onDeleteClicked(contact)
                }
                true
            }
            menu.show()
        }
    }

    private object ContactDiff : DiffUtil.ItemCallback<ContactRow>() {
        override fun areItemsTheSame(oldItem: ContactRow, newItem: ContactRow) =
            oldItem.contact.id == newItem.contact.id

        override fun areContentsTheSame(oldItem: ContactRow, newItem: ContactRow) =
            oldItem == newItem
    }

    companion object {
        private const val MENU_EDIT = 1
        private const val MENU_DELETE = 2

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
