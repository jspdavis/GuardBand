package com.example.guardband.ui.track

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.data.model.CircleRole
import com.example.guardband.ui.avatar.AvatarImage
import com.google.android.material.card.MaterialCardView

/**
 * RecyclerView adapter for Circle members in Track's bottom panel and in
 * Circle Management (where [onRemoveClick] is supplied for admins).
 */
internal class CircleMemberAdapter(
    private val onMemberClick: (CircleMemberUi) -> Unit,
    private val onRemoveClick: ((CircleMemberUi) -> Unit)? = null
) : ListAdapter<CircleMemberAdapter.Item, CircleMemberAdapter.ViewHolder>(DIFF) {

    data class Item(
        val member: CircleMemberUi,
        val isSelected: Boolean,
        val canRemove: Boolean
    )

    fun submitMembers(
        members: List<CircleMemberUi>,
        selectedUid: String?,
        isAdmin: Boolean = false
    ) {
        submitList(
            members.map { member ->
                Item(
                    member = member,
                    isSelected = member.uid == selectedUid,
                    canRemove = isAdmin && onRemoveClick != null && !member.isCurrentUser
                )
            }
        )
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_circle_member, parent, false)
        return ViewHolder(view, onMemberClick, onRemoveClick)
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
        private val onMemberClick: (CircleMemberUi) -> Unit,
        private val onRemoveClick: ((CircleMemberUi) -> Unit)?
    ) : RecyclerView.ViewHolder(itemView) {

        private val card: MaterialCardView = itemView.findViewById(R.id.card_circle_member)
        private val avatarView: ImageView = itemView.findViewById(R.id.iv_circle_member_avatar)
        private val initialsView: TextView = itemView.findViewById(R.id.tv_circle_member_initials)
        private val statusDot: View = itemView.findViewById(R.id.view_circle_member_status_dot)
        private val tvName: TextView = itemView.findViewById(R.id.tv_circle_member_name)
        private val tvRole: TextView = itemView.findViewById(R.id.tv_circle_member_role)
        private val tvBand: TextView = itemView.findViewById(R.id.tv_circle_member_band)
        private val tvLocation: TextView = itemView.findViewById(R.id.tv_circle_member_location)
        private val tvStatus: TextView = itemView.findViewById(R.id.tv_circle_member_status)
        private val btnRemove: ImageButton = itemView.findViewById(R.id.ib_circle_member_remove)

        private val avatarImage = AvatarImage(avatarView, initialsView)
        private var boundPhotoUrl: String? = null
        private var boundInitials: String? = null
        private var currentItem: Item? = null

        init {
            card.setOnClickListener {
                currentItem?.let { onMemberClick(it.member) }
            }
            btnRemove.setOnClickListener {
                currentItem?.let { onRemoveClick?.invoke(it.member) }
            }
        }

        fun bind(item: Item) {
            currentItem = item
            val member = item.member
            val context = itemView.context

            val baseName = member.displayName.ifBlank {
                context.getString(R.string.label_track_wearer_unknown)
            }
            tvName.text = if (member.isCurrentUser) {
                "$baseName (${context.getString(R.string.label_circle_member_you)})"
            } else {
                baseName
            }

            tvRole.isVisible = member.role == CircleRole.WEARER

            tvBand.text = member.deviceId?.let {
                context.getString(R.string.label_circle_member_band, it)
            } ?: context.getString(R.string.label_circle_member_no_band)

            val locationBase = CircleMemberFormatting.locationText(context, member)
            val battery = CircleMemberFormatting.batterySummary(context, member)
            tvLocation.text = if (battery != null && member.hasReported) {
                "$locationBase · $battery"
            } else {
                locationBase
            }

            val statusColor = context.getColor(CircleMemberFormatting.statusColorRes(member))
            statusDot.backgroundTintList = ColorStateList.valueOf(statusColor)
            tvStatus.text = CircleMemberFormatting.statusText(context, member)
            tvStatus.setTextColor(statusColor)

            if (boundPhotoUrl != member.face.photoUrl || boundInitials != member.face.initials) {
                boundPhotoUrl = member.face.photoUrl
                boundInitials = member.face.initials
                avatarImage.show(member.face.photoUrl, member.face.initials)
            }

            val strokePx = if (item.isSelected) {
                (2f * context.resources.displayMetrics.density).toInt()
            } else {
                0
            }
            card.strokeWidth = strokePx

            btnRemove.isVisible = item.canRemove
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
