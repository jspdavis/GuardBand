package com.example.guardband.ui.contacts

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.ui.avatar.AvatarImage
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * The Safety tab's Circles section ("People who watch over you" until 2026-12-11): one row per
 * guardian of the wearer's Circle, with a Primary switch and Remove. The
 * switch shows the stored value: a tap only asks ([onPrimaryToggled]), and
 * the row is re-bound to whatever the Circle record then says.
 */
class WatcherAdapter(
    private val onPrimaryToggled: (WatcherRow, Boolean) -> Unit,
    private val onRemoveClicked: (WatcherRow) -> Unit
) : ListAdapter<WatcherRow, WatcherAdapter.ViewHolder>(DIFF) {

    /** While a change is in flight every control is off. */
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
        private val primary: MaterialSwitch = itemView.findViewById(R.id.sw_safety_watcher_primary)
        private val remove: ImageButton = itemView.findViewById(R.id.ib_safety_watcher_remove)
        private val avatar = AvatarImage(
            itemView.findViewById(R.id.iv_safety_watcher_avatar),
            itemView.findViewById(R.id.tv_safety_watcher_initials)
        )
        private var bound: WatcherRow? = null

        fun bind(row: WatcherRow) {
            val context = itemView.context
            if (bound?.face != row.face) avatar.show(row.face.photoUrl, row.face.initials)
            bound = row
            name.text = row.name.ifBlank { context.getString(R.string.label_track_wearer_unknown) }

            primary.setOnCheckedChangeListener(null)
            primary.isChecked = row.isPrimary
            primary.isEnabled = row.primaryEnabled && !isMutating
            primary.setOnCheckedChangeListener { button, checked ->
                // Back to the stored value; the record's change moves it for real.
                button.setOnCheckedChangeListener(null)
                button.isChecked = row.isPrimary
                bind(row)
                onPrimaryToggled(row, checked)
            }

            remove.isEnabled = !isMutating
            remove.setOnClickListener { onRemoveClicked(row) }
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
