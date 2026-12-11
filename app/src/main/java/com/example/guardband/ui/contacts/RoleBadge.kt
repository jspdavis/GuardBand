package com.example.guardband.ui.contacts

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.example.guardband.R

/**
 * The Safety tab's role badges and face rings (Stitch safety_* mockups,
 * 2026-12-12): the member rows, the member dialog and the Watching cards
 * share them, so a role reads the same everywhere.
 *
 * A badge is a small pill: [Kind.BRAND] is the green tint with
 * brand_primary_dark text and an icon (Wearer, Primary, Primary Guardian);
 * [Kind.NEUTRAL] is the surface variant with text_secondary and no icon
 * (Guardian, Supporting Guardian).
 */
internal object RoleBadge {

    enum class Kind { BRAND, NEUTRAL }

    /** The badge of a member row or the member dialog. */
    fun bindMember(badge: View, icon: ImageView, label: TextView, row: WatcherRow) = when {
        row.isWearer -> bind(badge, icon, label, Kind.BRAND, R.string.label_safety_role_wearer, R.drawable.ic_band_wearer)
        row.isPrimary -> bind(badge, icon, label, Kind.BRAND, R.string.label_safety_role_primary, R.drawable.ic_shield)
        else -> bind(badge, icon, label, Kind.NEUTRAL, R.string.label_safety_role_guardian, null)
    }

    fun bind(badge: View, icon: ImageView, label: TextView, kind: Kind, @StringRes text: Int, @DrawableRes iconRes: Int?) {
        val context = badge.context
        val brand = kind == Kind.BRAND
        badge.setBackgroundResource(if (brand) R.drawable.bg_chip_tint else R.drawable.bg_badge_neutral)
        val color = ContextCompat.getColor(context, if (brand) R.color.brand_primary_dark else R.color.text_secondary)
        label.setText(text)
        label.setTextColor(color)
        icon.isVisible = iconRes != null
        if (iconRes != null) icon.setImageResource(iconRes)
    }

    /**
     * A face's ring: 2dp in the brand for [strong] (you, a Circle where you
     * are a primary guardian), else 1dp, the brand at 50% for [soft] or the
     * plain outline.
     */
    fun ring(ring: View, strong: Boolean, soft: Boolean = true) {
        val context = ring.context
        val density = context.resources.displayMetrics.density
        val width = ((if (strong) 2 else 1) * density).toInt().coerceAtLeast(1)
        val color = ContextCompat.getColor(
            context,
            when {
                strong -> R.color.brand_primary
                soft -> R.color.map_control_stroke
                else -> R.color.outline
            }
        )
        (ring.background.mutate() as? GradientDrawable)?.setStroke(width, color)
    }
}
