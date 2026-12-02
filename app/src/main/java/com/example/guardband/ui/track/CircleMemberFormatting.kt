package com.example.guardband.ui.track

import android.content.Context
import com.example.guardband.R
import com.example.guardband.ui.alert.AlertFormatting
import com.example.guardband.ui.alert.AlertRow

/**
 * Shared wording and colour helpers for [CircleMemberUi] across the Track
 * bottom sheet, selected-member card, and Circle Management screen.
 */
internal object CircleMemberFormatting {

    fun statusColorRes(member: CircleMemberUi): Int = when {
        member.deviceId == null || !member.hasReported -> R.color.text_secondary
        member.status == WearerLiveStatus.PANIC -> R.color.alert_panic
        member.status == WearerLiveStatus.SAFE -> R.color.alert_checkin
        else -> R.color.text_secondary
    }

    fun statusText(context: Context, member: CircleMemberUi): String = when {
        member.deviceId == null -> context.getString(R.string.label_circle_member_no_band)
        !member.hasReported -> context.getString(R.string.label_circle_status_no_data)
        member.status == WearerLiveStatus.PANIC -> context.getString(R.string.label_circle_status_panic)
        member.status == WearerLiveStatus.SAFE -> context.getString(R.string.label_circle_status_live)
        else -> {
            val ago = member.elapsed?.let { agoText(context, it) }
            if (ago != null) context.getString(R.string.label_circle_status_offline_ago, ago)
            else context.getString(R.string.label_circle_status_offline)
        }
    }

    fun locationText(context: Context, member: CircleMemberUi): String = when {
        member.deviceId == null -> context.getString(R.string.label_circle_location_unknown)
        !member.hasFix -> context.getString(R.string.label_circle_location_unknown)
        member.locationFromTracking -> context.getString(R.string.label_circle_location_moving)
        !member.placeName.isNullOrBlank() -> member.placeName
        else -> {
            val loc = member.location!!
            String.format("%.4f, %.4f", loc.lat, loc.lng)
        }
    }

    fun agoText(context: Context, elapsed: Elapsed): String = when (elapsed) {
        is Elapsed.Seconds -> context.getString(R.string.label_device_just_now)
        is Elapsed.Minutes -> context.resources.getQuantityString(
            R.plurals.label_alert_minutes_ago, elapsed.value.toInt(), elapsed.value.toInt()
        )
        is Elapsed.Hours -> context.resources.getQuantityString(
            R.plurals.label_alert_hours_ago, elapsed.value.toInt(), elapsed.value.toInt()
        )
        is Elapsed.Days -> context.resources.getQuantityString(
            R.plurals.label_device_days_ago, elapsed.value.toInt(), elapsed.value.toInt()
        )
    }

    fun batterySummary(context: Context, member: CircleMemberUi): String? {
        val battery = member.battery ?: return null
        return context.getString(
            if (battery.isCharging) R.string.label_alert_battery_level_charging
            else R.string.label_alert_battery_level,
            battery.percent
        )
    }

    fun lastAlertTime(context: Context, member: CircleMemberUi): String? {
        val alert = member.latestAlert ?: return null
        return AlertFormatting.relativeTime(context, AlertRow(alert, elapsed = member.elapsed))
    }
}
