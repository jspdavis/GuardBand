package com.example.guardband.ui.track

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
        private val statusDot: View = itemView.findViewById(R.id.view_circle_chip_status_dot)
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

            val firstName = member.displayName.trim().substringBefore(" ")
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
            val color = context.getColor(CircleMemberFormatting.statusColorRes(member))
            statusDot.backgroundTintList = ColorStateList.valueOf(color)
        }

        fun recycle() {
            boundPhotoUrl = null
            boundInitials = null
            avatarImage.dispose()
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<Item>() {
            override fun areItemsTheSame(oldItem: Item, newItem: Item): Boolean =
                oldItem.member.uid == newItem.member.uid

            override fun areContentsTheSame(oldItem: Item, newItem: Item): Boolean =
                oldItem == newItem
        }
    }
}
