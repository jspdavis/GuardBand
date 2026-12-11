package com.example.guardband.ui.contacts

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R

/**
 * The Safety tab's Watching section ("People you look out for" until 2026-12-11): one row per
 * Circle the account guards, with Leave, and Stop being primary where the
 * wearer made it a primary guardian.
 */
class GuardedAdapter(
    private val onLeaveClicked: (GuardedRow) -> Unit,
    private val onStepDownClicked: (GuardedRow) -> Unit
) : ListAdapter<GuardedRow, GuardedAdapter.ViewHolder>(DIFF) {

    /** While a change is in flight every button is off. */
    var isMutating: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount)
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_safety_guarded, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(getItem(position))

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val name: TextView = itemView.findViewById(R.id.tv_safety_guarded_name)
        private val primary: View = itemView.findViewById(R.id.tv_safety_guarded_primary)
        private val stepDown: View = itemView.findViewById(R.id.btn_safety_guarded_step_down)
        private val leave: View = itemView.findViewById(R.id.btn_safety_guarded_leave)

        fun bind(row: GuardedRow) {
            val context = itemView.context
            name.text = row.wearerLabel.takeIf { it.isNotEmpty() }
                ?.let { context.getString(R.string.title_circle_of, it) }
                ?: context.getString(R.string.label_track_wearer_unknown)
            primary.isVisible = row.isPrimary
            stepDown.isVisible = row.isPrimary
            stepDown.isEnabled = !isMutating
            leave.isEnabled = !isMutating
            stepDown.setOnClickListener { onStepDownClicked(row) }
            leave.setOnClickListener { onLeaveClicked(row) }
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<GuardedRow>() {
            override fun areItemsTheSame(oldItem: GuardedRow, newItem: GuardedRow) = oldItem.circleId == newItem.circleId
            override fun areContentsTheSame(oldItem: GuardedRow, newItem: GuardedRow) = oldItem == newItem
        }
    }
}
