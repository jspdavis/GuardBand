package com.example.guardband.ui.track

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.ui.avatar.AvatarImage

/**
 * Horizontal scrollable avatar strip for Circle members in Track's bottom panel.
 * Face and first name only: the status dot was removed on 2026-12-11, because
 * only the wearer has a band to report on and the signal stub already says
 * what it last sent.
 *
 * Styled from Stitch's home_track_wearer (2026-12-12): a brand ring for you
 * and for each primary guardian, who also gets a shield; an outline ring
 * and a grey name for everyone else.
 */
internal class CircleAvatarStripAdapter(
    private val onMemberClick: (CircleMemberUi) -> Unit
) : ListAdapter<CircleAvatarStripAdapter.Item, CircleAvatarStripAdapter.ViewHolder>(DIFF) {

    data class Item(
        val member: CircleMemberUi,
        val isSelected: Boolean
    )

    fun submitMembers(members: List<CircleMemberUi>, selectedUid: String?) {
        submitList(members.map { Item(it, it.uid == selectedUid) })
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_circle_avatar_chip, parent, false)
        return ViewHolder(view, onMemberClick)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onViewRecycled(holder: ViewHolder) {
        holder.recycle()
        super.onViewRecycled(holder)
    }

    class ViewHolder(
        itemView: View,
        private val onMemberClick: (CircleMemberUi) -> Unit
    ) : RecyclerView.ViewHolder(itemView) {

        private val avatarView: ImageView = itemView.findViewById(R.id.iv_circle_chip_avatar)
        private val initialsView: TextView = itemView.findViewById(R.id.tv_circle_chip_initials)
        private val selectedRing: View = itemView.findViewById(R.id.view_circle_chip_selected_ring)
        private val ring: View = itemView.findViewById(R.id.view_circle_chip_ring)
        private val primaryBadge: View = itemView.findViewById(R.id.iv_circle_chip_primary_badge)
        private val tvName: TextView = itemView.findViewById(R.id.tv_circle_chip_name)

        private val avatarImage = AvatarImage(avatarView, initialsView)
        private var boundPhotoUrl: String? = null
        private var boundInitials: String? = null
        private var currentItem: Item? = null

        init {
            itemView.setOnClickListener {
                currentItem?.let { onMemberClick(it.member) }
            }
        }

        fun bind(item: Item) {
            currentItem = item
            val member = item.member
            val context = itemView.context

            // Already the name others see (its display name, else its first name).
            val firstName = member.displayName.trim()
                .ifBlank { context.getString(R.string.label_track_wearer_unknown) }
            tvName.text = if (member.isCurrentUser) {
                context.getString(R.string.label_circle_member_you)
            } else {
                firstName
            }

            if (boundPhotoUrl != member.face.photoUrl || boundInitials != member.face.initials) {
                boundPhotoUrl = member.face.photoUrl
                boundInitials = member.face.initials
                avatarImage.show(member.face.photoUrl, member.face.initials)
            }

            selectedRing.isVisible = item.isSelected

            // You and the primary guardians in brand green, the rest quieter.
            val marked = member.isCurrentUser || member.isPrimary
            val density = context.resources.displayMetrics.density
            (ring.background.mutate() as? GradientDrawable)?.setStroke(
                ((if (marked) MARKED_RING_DP else PLAIN_RING_DP) * density).toInt().coerceAtLeast(1),
                context.getColor(if (marked) R.color.brand_primary else R.color.outline)
            )
            primaryBadge.isVisible = member.isPrimary
            tvName.setTextColor(context.getColor(if (marked) R.color.text_primary else R.color.text_secondary))
        }

        fun recycle() {
            boundPhotoUrl = null
            boundInitials = null
            avatarImage.dispose()
        }
    }

    private companion object {
        const val MARKED_RING_DP = 2f
        const val PLAIN_RING_DP = 1f

        val DIFF = object : DiffUtil.ItemCallback<Item>() {
            override fun areItemsTheSame(oldItem: Item, newItem: Item): Boolean =
                oldItem.member.uid == newItem.member.uid

            override fun areContentsTheSame(oldItem: Item, newItem: Item): Boolean =
                oldItem == newItem
        }
    }
}
