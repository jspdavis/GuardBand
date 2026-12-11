package com.example.guardband.ui.contacts

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.ui.avatar.AvatarImage

/**
 * The Safety tab's Circles section (Stitch safety_circles, 2026-12-12): the
 * wearer's own row first ("You", the Wearer badge), then one row per
 * guardian with a Primary or Guardian badge. **Holding** a guardian's row
 * opens the member dialog ([onRowHeld]), where it is made primary or
 * removed; a tap does nothing (the user's choice, 2026-12-12), and the
 * wearer's own row does nothing either way. TalkBack offers the hold as a
 * "Manage" action. (A Primary switch and a Remove button sat on each row
 * until 2026-12-12.)
 */
class WatcherAdapter(
    private val onRowHeld: (WatcherRow) -> Unit
) : ListAdapter<WatcherRow, WatcherAdapter.ViewHolder>(DIFF) {

    /** While a change is in flight no row opens its dialog. */
    var isMutating: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount)
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_safety_watcher, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(getItem(position))

    override fun onViewRecycled(holder: ViewHolder) {
        holder.recycle()
        super.onViewRecycled(holder)
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val name: TextView = itemView.findViewById(R.id.tv_safety_watcher_name)
        private val ring: View = itemView.findViewById(R.id.view_safety_watcher_ring)
        private val badge: View = itemView.findViewById(R.id.ll_safety_watcher_badge)
        private val badgeIcon: ImageView = itemView.findViewById(R.id.iv_safety_watcher_badge_icon)
        private val badgeText: TextView = itemView.findViewById(R.id.tv_safety_watcher_badge)
        private val avatar = AvatarImage(
            itemView.findViewById(R.id.iv_safety_watcher_avatar),
            itemView.findViewById(R.id.tv_safety_watcher_initials)
        )
        private var bound: WatcherRow? = null

        fun bind(row: WatcherRow) {
            val context = itemView.context
            if (bound?.face != row.face) avatar.show(row.face.photoUrl, row.face.initials)
            bound = row
            val shown = if (row.isWearer) context.getString(R.string.label_safety_you)
            else row.name.ifBlank { context.getString(R.string.label_track_wearer_unknown) }
            name.text = shown
            RoleBadge.ring(ring, strong = row.isWearer)
            RoleBadge.bindMember(badge, badgeIcon, badgeText, row)

            itemView.setOnClickListener(null)
            itemView.isClickable = false
            if (row.isWearer) {
                itemView.setOnLongClickListener(null)
                itemView.isLongClickable = false
                itemView.contentDescription = null
                // A recycled guardian row's "Manage" label goes too.
                ViewCompat.replaceAccessibilityAction(itemView, AccessibilityActionCompat.ACTION_LONG_CLICK, null, null)
            } else {
                itemView.isEnabled = !isMutating
                itemView.setOnLongClickListener {
                    onRowHeld(row)
                    true
                }
                itemView.contentDescription =
                    context.getString(R.string.cd_safety_member_details, shown, badgeText.text)
                ViewCompat.replaceAccessibilityAction(
                    itemView, AccessibilityActionCompat.ACTION_LONG_CLICK,
                    context.getString(R.string.cd_safety_member_action), null
                )
            }
        }

        fun recycle() {
            bound = null
            avatar.dispose()
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<WatcherRow>() {
            override fun areItemsTheSame(oldItem: WatcherRow, newItem: WatcherRow) = oldItem.uid == newItem.uid
            override fun areContentsTheSame(oldItem: WatcherRow, newItem: WatcherRow) = oldItem == newItem
        }
    }
}
