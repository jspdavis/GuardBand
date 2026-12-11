package com.example.guardband.ui.contacts

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.ui.alert.AlertFormatting
import com.example.guardband.ui.avatar.AvatarImage
import com.example.guardband.ui.device.BandPosition
import com.example.guardband.ui.track.Elapsed
import com.google.android.material.button.MaterialButton

/**
 * The Safety tab's Watching section (Stitch safety_watching, 2026-12-12):
 * one card per Circle the account guards, with the wearer's face, a Primary
 * Guardian or Supporting Guardian badge, View Map ([onViewMapClicked]: Track
 * on that band), Leave Circle, and Step down as Primary where the wearer
 * made this account a primary guardian.
 *
 * A primary guardian's card has the brand ring and a green View Map; a
 * supporting guardian's the plain outline and a neutral one.
 *
 * The face is the wearer's photo once read, with a dot that is green while
 * the band is reporting and grey otherwise ("Reporting", never "Online");
 * the strip under it says where the band last was, how long ago, and its
 * battery ([GuardedRow.band]). Both stay hidden until the band is read.
 */
class GuardedAdapter(
    private val onViewMapClicked: (GuardedRow) -> Unit,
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

    override fun onViewRecycled(holder: ViewHolder) {
        holder.recycle()
        super.onViewRecycled(holder)
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val name: TextView = itemView.findViewById(R.id.tv_safety_guarded_name)
        private val ring: View = itemView.findViewById(R.id.view_safety_guarded_ring)
        private val badge: View = itemView.findViewById(R.id.ll_safety_guarded_badge)
        private val badgeIcon: ImageView = itemView.findViewById(R.id.iv_safety_guarded_badge_icon)
        private val badgeText: TextView = itemView.findViewById(R.id.tv_safety_guarded_badge)
        private val viewMap: MaterialButton = itemView.findViewById(R.id.btn_safety_guarded_view_map)
        private val stepDown: View = itemView.findViewById(R.id.btn_safety_guarded_step_down)
        private val leave: View = itemView.findViewById(R.id.btn_safety_guarded_leave)
        private val dot: View = itemView.findViewById(R.id.view_safety_guarded_dot)
        private val strip: View = itemView.findViewById(R.id.ll_safety_guarded_strip)
        private val placeIcon: ImageView = itemView.findViewById(R.id.iv_safety_guarded_place)
        private val place: TextView = itemView.findViewById(R.id.tv_safety_guarded_place)
        private val batteryIcon: ImageView = itemView.findViewById(R.id.iv_safety_guarded_battery)
        private val battery: TextView = itemView.findViewById(R.id.tv_safety_guarded_battery)
        private val avatar = AvatarImage(
            itemView.findViewById(R.id.iv_safety_guarded_avatar),
            itemView.findViewById(R.id.tv_safety_guarded_initials)
        )
        private var bound: GuardedRow? = null

        fun bind(row: GuardedRow) {
            val context = itemView.context
            val face = row.face
            if (bound?.face != face) avatar.show(face?.photoUrl, face?.initials.orEmpty())
            bound = row
            val wearer = row.wearerLabel.ifEmpty { context.getString(R.string.label_track_wearer_unknown) }
            name.text = row.wearerLabel.takeIf { it.isNotEmpty() }
                ?.let { context.getString(R.string.title_circle_of, it) }
                ?: context.getString(R.string.label_track_wearer_unknown)
            bindBand(context, row, wearer)

            itemView.setBackgroundResource(if (row.isPrimary) R.drawable.bg_safety_card else R.drawable.bg_safety_card_outline)
            RoleBadge.ring(ring, strong = row.isPrimary, soft = false)
            if (row.isPrimary) {
                RoleBadge.bind(badge, badgeIcon, badgeText, RoleBadge.Kind.BRAND,
                    R.string.label_safety_role_primary_guardian, R.drawable.ic_shield)
            } else {
                RoleBadge.bind(badge, badgeIcon, badgeText, RoleBadge.Kind.NEUTRAL,
                    R.string.label_safety_role_supporting, null)
            }

            // View Map: green for a primary guardian, neutral otherwise.
            viewMap.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, if (row.isPrimary) R.color.green_tint else R.color.surface_card)
            )
            val mapText = ContextCompat.getColorStateList(
                context, if (row.isPrimary) R.color.button_on_tint_state else R.color.button_line_text_state
            )
            viewMap.setTextColor(mapText)
            viewMap.iconTint = mapText

            stepDown.isVisible = row.isPrimary
            viewMap.isEnabled = !isMutating && row.bandId != null
            stepDown.isEnabled = !isMutating
            leave.isEnabled = !isMutating
            viewMap.setOnClickListener { onViewMapClicked(row) }
            stepDown.setOnClickListener { onStepDownClicked(row) }
            leave.setOnClickListener { onLeaveClicked(row) }
        }

        /** The dot and the strip, from the band's latest report; hidden until it is read. */
        private fun bindBand(context: Context, row: GuardedRow, wearer: String) {
            val band = row.band
            dot.isVisible = band != null && band.hasReported
            strip.isVisible = band != null
            if (band == null) return

            (dot.background.mutate() as? GradientDrawable)?.setColor(
                ContextCompat.getColor(context, if (band.isReporting) R.color.brand_primary else R.color.offline)
            )
            dot.contentDescription = context.getString(
                if (band.isReporting) R.string.cd_safety_band_reporting else R.string.cd_safety_band_quiet, wearer
            )

            val accent = ContextCompat.getColor(context, if (row.isPrimary) R.color.brand_primary_dark else R.color.text_secondary)
            placeIcon.imageTintList = ColorStateList.valueOf(accent)
            place.text = if (!band.hasReported) context.getString(R.string.label_safety_band_not_yet)
            else placeLine(context, band)

            val reading = band.battery
            batteryIcon.isVisible = reading != null
            battery.isVisible = reading != null
            if (reading != null) {
                val color = if (band.isBatteryLow || reading.isCharging) {
                    ContextCompat.getColor(context, AlertFormatting.batteryColor(reading))
                } else accent
                batteryIcon.setImageResource(AlertFormatting.batteryIcon(reading))
                batteryIcon.imageTintList = ColorStateList.valueOf(color)
                battery.text = context.getString(R.string.label_safety_battery, reading.percent)
                battery.setTextColor(color)
                battery.contentDescription = context.getString(R.string.cd_safety_battery, reading.percent)
            }
        }

        /** "Mandaue · 4 min ago", "On the move · just now", "Last seen 2 hr ago"; never coordinates. */
        private fun placeLine(context: Context, band: GuardedBand): String {
            val ago = band.elapsed?.let { agoText(context, it) }
            val where = when (val position = band.position) {
                is BandPosition.Named -> position.name
                BandPosition.Moving -> context.getString(R.string.label_track_profile_on_the_move)
                BandPosition.None -> context.getString(R.string.label_track_signal_no_location)
                // An alert's place with no name (yet): say when, not where.
                BandPosition.Unnamed -> return ago?.let { context.getString(R.string.label_device_status_last_seen, it) }
                    ?: context.getString(R.string.label_device_status_last_seen_unknown)
            }
            return ago?.let { context.getString(R.string.label_safety_band_line, where, it) } ?: where
        }

        private fun agoText(context: Context, elapsed: Elapsed): String {
            val resources = context.resources
            return when (elapsed) {
                is Elapsed.Seconds -> context.getString(R.string.label_device_just_now)
                is Elapsed.Minutes -> resources.getQuantityString(R.plurals.label_alert_minutes_ago, elapsed.value.toInt(), elapsed.value.toInt())
                is Elapsed.Hours -> resources.getQuantityString(R.plurals.label_alert_hours_ago, elapsed.value.toInt(), elapsed.value.toInt())
                is Elapsed.Days -> resources.getQuantityString(R.plurals.label_device_days_ago, elapsed.value.toInt(), elapsed.value.toInt())
            }
        }

        fun recycle() {
            bound = null
            avatar.dispose()
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<GuardedRow>() {
            override fun areItemsTheSame(oldItem: GuardedRow, newItem: GuardedRow) = oldItem.circleId == newItem.circleId
            override fun areContentsTheSame(oldItem: GuardedRow, newItem: GuardedRow) = oldItem == newItem
        }
    }
}
