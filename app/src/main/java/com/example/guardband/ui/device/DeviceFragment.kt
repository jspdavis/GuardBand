package com.example.guardband.ui.device

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.guardband.R
import com.example.guardband.ui.alert.AlertFormatting
import com.example.guardband.ui.alert.AlertRow
import com.example.guardband.ui.alert.AlertViewModel
import com.example.guardband.ui.avatar.AvatarImage
import com.example.guardband.ui.bandviewer.BandViewer
import com.example.guardband.ui.contacts.ContactDialogs
import com.example.guardband.ui.contacts.ContactsViewModel
import com.example.guardband.ui.home.HomeViewModel
import com.example.guardband.ui.onboarding.OnboardingActivity
import com.example.guardband.ui.onboarding.OnboardingMode
import com.example.guardband.ui.track.Elapsed
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Device tab (the Profile tab until 2026-10-27): the account header, the
 * band card (with Pair a band when no band is worn), the connected account and how the band
 * works. See [DeviceViewModel] for where each value comes from.
 *
 * **It adds no listener.** It hands [DeviceViewModel] the state of the two
 * host-scoped ViewModels that already read the data: [AlertViewModel] (the
 * history window) and [ContactsViewModel] (the account's own number). It never
 * collects their events, which belong to their own screens.
 *
 * Nothing on this screen shows a coordinate: positions are place names, or
 * a pointer to the map.
 *
 * The band viewer (`fl_device_band_viewer`) is a [BandViewer], visual only.
 *
 * View ids: ib_device_settings, ib_device_notifications, ll_device_header,
 * iv_device_avatar, tv_device_avatar_initials, tv_device_name,
 * tv_device_email, fl_device_band_viewer, card_device_band, tv_device_band_name, tv_device_band_id,
 * tv_device_band_status, progress_device_band, tv_device_band_message,
 * btn_device_pair (only while Unpaired),
 * ll_device_band_details, ll_device_battery, iv_device_battery_icon,
 * tv_device_battery, tv_device_no_alerts, ll_device_last_alert,
 * iv_device_last_alert_icon, tv_device_last_alert_type,
 * tv_device_last_alert_time, tv_device_last_alert_place, tv_device_position,
 * card_device_account, tv_device_sign_in_method, tv_device_verification,
 * row_device_display_name, row_device_phone, card_device_how.
 *
 * The display name editor (2026-12-12) is a MaterialAlertDialog on
 * `dialog_display_name.xml`: til_display_name, et_display_name. The phone
 * editor (2026-12-10) is one on
 * `dialog_own_phone.xml`: til_own_phone, et_own_phone, tv_own_phone_note.
 */
class DeviceFragment : Fragment(R.layout.fragment_device) {

    private lateinit var avatarImage: AvatarImage
    private lateinit var tvName: TextView
    private lateinit var tvEmail: TextView
    private lateinit var tvBandId: TextView
    private lateinit var tvBandStatus: TextView
    private lateinit var progressBand: ProgressBar
    private lateinit var tvBandMessage: TextView
    private lateinit var btnPair: View
    private lateinit var llBandDetails: View
    private lateinit var ivBatteryIcon: ImageView
    private lateinit var tvBattery: TextView
    private lateinit var tvNoAlerts: TextView
    private lateinit var llLastAlert: View
    private lateinit var ivLastAlertIcon: ImageView
    private lateinit var tvLastAlertType: TextView
    private lateinit var tvLastAlertTime: TextView
    private lateinit var tvLastAlertPlace: TextView
    private lateinit var tvPosition: TextView
    private lateinit var tvSignInMethod: TextView
    private lateinit var tvVerification: TextView
    private lateinit var rowDisplayName: TextView
    private lateinit var rowPhone: TextView

    /**
     * The band viewer at the top. The tab knows only the interface, not
     * whether frames or a 3D model are behind it. Active only while the tab
     * is on screen and resumed; released with the view.
     */
    private var bandViewer: BandViewer? = null

    private val viewModel: DeviceViewModel by viewModels { DeviceViewModel.Factory }
    private val homeViewModel: HomeViewModel by activityViewModels { HomeViewModel.Factory }
    private val alertViewModel: AlertViewModel by activityViewModels { AlertViewModel.Factory }
    private val contactsViewModel: ContactsViewModel by activityViewModels { ContactsViewModel.Factory }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<ImageButton>(R.id.ib_device_settings)
            .setOnClickListener { homeViewModel.onSettingsClicked() }
        view.findViewById<ImageButton>(R.id.ib_device_notifications)
            .setOnClickListener { homeViewModel.onNotificationsClicked() }

        avatarImage = AvatarImage(
            view.findViewById(R.id.iv_device_avatar),
            view.findViewById(R.id.tv_device_avatar_initials)
        )
        tvName = view.findViewById(R.id.tv_device_name)
        tvEmail = view.findViewById(R.id.tv_device_email)
        tvBandId = view.findViewById(R.id.tv_device_band_id)
        tvBandStatus = view.findViewById(R.id.tv_device_band_status)
        progressBand = view.findViewById(R.id.progress_device_band)
        tvBandMessage = view.findViewById(R.id.tv_device_band_message)
        llBandDetails = view.findViewById(R.id.ll_device_band_details)
        ivBatteryIcon = view.findViewById(R.id.iv_device_battery_icon)
        tvBattery = view.findViewById(R.id.tv_device_battery)
        tvNoAlerts = view.findViewById(R.id.tv_device_no_alerts)
        llLastAlert = view.findViewById(R.id.ll_device_last_alert)
        ivLastAlertIcon = view.findViewById(R.id.iv_device_last_alert_icon)
        tvLastAlertType = view.findViewById(R.id.tv_device_last_alert_type)
        tvLastAlertTime = view.findViewById(R.id.tv_device_last_alert_time)
        tvLastAlertPlace = view.findViewById(R.id.tv_device_last_alert_place)
        tvPosition = view.findViewById(R.id.tv_device_position)
        tvSignInMethod = view.findViewById(R.id.tv_device_sign_in_method)
        tvVerification = view.findViewById(R.id.tv_device_verification)
        rowDisplayName = view.findViewById(R.id.row_device_display_name)
        rowDisplayName.setOnClickListener { viewModel.onDisplayNameRowClicked() }
        rowPhone = view.findViewById(R.id.row_device_phone)
        rowPhone.setOnClickListener { viewModel.onPhoneRowClicked() }

        // The upgrade path too: a guardian pairs a band here and becomes a
        // wearer; onboarding then asks for a Circle only if they have none.
        btnPair = view.findViewById(R.id.btn_device_pair)
        btnPair.setOnClickListener {
            startActivity(OnboardingActivity.intent(requireContext(), OnboardingMode.PAIR))
        }

        bandViewer = BandViewer.create(requireContext()).also { viewer ->
            view.findViewById<FrameLayout>(R.id.fl_device_band_viewer).addView(
                viewer.view,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::render)
            }
        }
        // Its own collector, so a band update does not re-request the photo:
        // only a different face reaches the avatar.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.map { it.header.face }.distinctUntilChanged()
                    .collect { face -> avatarImage.show(face.photoUrl, face.initials) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                alertViewModel.uiState.collect(viewModel::onAlertsChanged)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect(::handleEvent)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                contactsViewModel.uiState.collect(viewModel::onContactsChanged)
            }
        }
    }

    // The viewer animates and holds decoded frames only while this tab is
    // both showing (the host hides tabs rather than destroying them) and
    // resumed (not in the background).
    override fun onResume() {
        super.onResume()
        bandViewer?.setActive(!isHidden)
    }

    override fun onPause() {
        bandViewer?.setActive(false)
        super.onPause()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        bandViewer?.setActive(!hidden && isResumed)
    }

    override fun onDestroyView() {
        bandViewer?.release()
        bandViewer = null
        avatarImage.dispose()
        super.onDestroyView()
    }

    private fun render(state: DeviceUiState) {
        tvName.text = state.header.name
        tvEmail.text = state.header.email

        when (val pairing = state.pairing) {
            DevicePairing.Loading -> renderBandsLoading()
            DevicePairing.Unpaired -> renderUnpaired()
            is DevicePairing.Paired -> renderBand(pairing)
        }

        tvSignInMethod.setText(
            when (state.account.signInMethod) {
                SignInMethod.EMAIL -> R.string.label_device_sign_in_email
                SignInMethod.GOOGLE -> R.string.label_device_sign_in_google
                SignInMethod.EMAIL_AND_GOOGLE -> R.string.label_device_sign_in_both
                SignInMethod.UNKNOWN -> R.string.label_device_sign_in_unknown
            }
        )
        tvVerification.setText(
            if (state.account.emailVerified) R.string.label_account_verified
            else R.string.label_account_not_verified
        )

        rowDisplayName.text = getString(R.string.label_device_display_name, state.shownDisplayName)
        rowDisplayName.isEnabled = !state.isSavingDisplayName
        rowPhone.text = state.ownPhone?.let { getString(R.string.label_device_phone, it) }
            ?: getString(R.string.label_device_phone_none)
        rowPhone.isEnabled = !state.isSavingPhone
    }

    private fun handleEvent(event: DeviceEvent) {
        when (event) {
            is DeviceEvent.ShowMessage -> Toast.makeText(requireContext(), event.text, Toast.LENGTH_SHORT).show()
            is DeviceEvent.ShowPhoneEditor -> showPhoneEditor(event.phone)
            is DeviceEvent.ShowDisplayNameEditor -> showDisplayNameEditor(event.current)
        }
    }

    /**
     * Save hands the field over as typed: the ViewModel decides what it means
     * (cleared, or the first name, goes back to the first name).
     */
    private fun showDisplayNameEditor(current: String) {
        val content = layoutInflater.inflate(R.layout.dialog_display_name, null)
        val field = content.findViewById<TextInputEditText>(R.id.et_display_name)
        field.setText(current)
        field.setSelection(field.text?.length ?: 0)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.title_display_name)
            .setView(content)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_display_name_save) { _, _ ->
                viewModel.onDisplayNameSubmitted(field.text?.toString().orEmpty())
            }
            .show()
    }

    /** Save hands the field over as typed; Remove is offered only when a number is stored. */
    private fun showPhoneEditor(phone: String?) {
        val content = layoutInflater.inflate(R.layout.dialog_own_phone, null)
        val field = content.findViewById<TextInputEditText>(R.id.et_own_phone)
        val layout = content.findViewById<TextInputLayout>(R.id.til_own_phone)
        field.setText(phone.orEmpty())
        layout.helperText = ContactDialogs.phoneHelper(requireContext(), phone.orEmpty())
        field.doAfterTextChanged {
            layout.helperText = ContactDialogs.phoneHelper(requireContext(), it?.toString().orEmpty())
        }
        val builder = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.title_own_phone)
            .setView(content)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_own_phone_save) { _, _ ->
                viewModel.onPhoneSubmitted(field.text?.toString().orEmpty())
            }
        if (phone != null) {
            builder.setNeutralButton(R.string.btn_own_phone_remove) { _, _ -> viewModel.onPhoneRemoveClicked() }
        }
        builder.show()
    }

    /** Which band the account wears is not known yet: the card's own spinner. */
    private fun renderBandsLoading() {
        tvBandId.text = ""
        tvBandStatus.isVisible = false
        progressBand.isVisible = true
        llBandDetails.isVisible = false
        tvBandMessage.isVisible = false
        btnPair.isVisible = false
    }

    /** No band worn: the card offers Pair a band, and nothing else. */
    private fun renderUnpaired() {
        tvBandId.text = ""
        tvBandStatus.isVisible = false
        progressBand.isVisible = false
        llBandDetails.isVisible = false
        tvBandMessage.isVisible = false
        btnPair.isVisible = true
    }

    private fun renderBand(pairing: DevicePairing.Paired) {
        val band = pairing.band
        tvBandId.text = getString(R.string.label_device_band_id, pairing.bandId)
        btnPair.isVisible = false

        progressBand.isVisible = band.isLoading
        val message = when {
            band.errorMessage != null -> band.errorMessage
            band.showsNoData -> getString(R.string.label_device_no_data)
            else -> null
        }
        tvBandMessage.isVisible = message != null
        tvBandMessage.text = message
        llBandDetails.isVisible = band.hasReported

        tvBandStatus.isVisible = band.hasReported
        if (band.hasReported) renderStatus(band)
        if (!band.hasReported) return

        renderBattery(band)
        renderLastAlert(band.lastAlert)
        tvPosition.text = when (val position = band.position) {
            BandPosition.None -> getString(R.string.label_device_position_none)
            is BandPosition.Named -> position.name
            BandPosition.Unnamed -> getString(R.string.label_device_place_unnamed)
            BandPosition.Moving -> getString(R.string.label_device_position_moving)
        }
    }

    /** "Reporting" in green, else "Last seen 5 min ago" in grey. DESIGN: Jul */
    private fun renderStatus(band: BandCard) {
        val context = requireContext()
        if (band.isReporting) {
            tvBandStatus.setText(R.string.label_device_status_reporting)
            tvBandStatus.setTextColor(context.getColor(R.color.success_green))
            return
        }
        tvBandStatus.setTextColor(context.getColor(R.color.text_secondary))
        tvBandStatus.text = when (val elapsed = band.lastSeen) {
            null -> getString(R.string.label_device_status_last_seen_unknown)
            else -> getString(R.string.label_device_status_last_seen, agoText(elapsed))
        }
    }

    /** The alert rows' battery symbol and colour: orange at 20% or below. */
    private fun renderBattery(band: BandCard) {
        val battery = band.battery
        ivBatteryIcon.isVisible = battery != null
        if (battery == null) {
            tvBattery.setText(R.string.label_device_battery_unknown)
            tvBattery.setTextColor(requireContext().getColor(R.color.text_primary))
            tvBattery.contentDescription = null
            return
        }
        val context = requireContext()
        ivBatteryIcon.setImageResource(AlertFormatting.batteryIcon(battery))
        ivBatteryIcon.imageTintList =
            ColorStateList.valueOf(context.getColor(AlertFormatting.batteryColor(battery)))
        tvBattery.text = getString(
            if (battery.isCharging) R.string.label_alert_battery_level_charging
            else R.string.label_alert_battery_level,
            battery.percent
        )
        tvBattery.setTextColor(
            context.getColor(if (band.isBatteryLow) R.color.alert_low_battery else R.color.text_primary)
        )
        tvBattery.contentDescription = getString(
            if (battery.isCharging) R.string.label_alert_battery_charging
            else R.string.label_alert_battery,
            battery.percent
        )
    }

    /**
     * The alert rows' type symbol, colour and wording, and "5 min ago". The
     * place is the name the alert screens found, never coordinates.
     */
    private fun renderLastAlert(lastAlert: LastAlert?) {
        tvNoAlerts.isVisible = lastAlert == null
        llLastAlert.isVisible = lastAlert != null
        if (lastAlert == null) return

        val context = requireContext()
        val type = lastAlert.alert.alertType()
        val color = context.getColor(AlertFormatting.typeColor(type))
        ivLastAlertIcon.setImageResource(AlertFormatting.typeIcon(type))
        ivLastAlertIcon.imageTintList = ColorStateList.valueOf(color)
        ivLastAlertIcon.backgroundTintList =
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, BADGE_ALPHA))
        tvLastAlertType.setText(AlertFormatting.typeLabel(type))
        tvLastAlertType.setTextColor(color)
        tvLastAlertTime.text = AlertFormatting.relativeTime(
            context, AlertRow(lastAlert.alert, elapsed = lastAlert.elapsed)
        )

        tvLastAlertPlace.isVisible = lastAlert.alert.location != null
        tvLastAlertPlace.text =
            lastAlert.placeName ?: getString(R.string.label_device_place_unnamed)
    }

    /** "just now", "5 min ago", "3 hr ago", "2 days ago". */
    private fun agoText(elapsed: Elapsed): String = when (elapsed) {
        is Elapsed.Seconds -> getString(R.string.label_device_just_now)
        is Elapsed.Minutes -> quantity(R.plurals.label_alert_minutes_ago, elapsed.value)
        is Elapsed.Hours -> quantity(R.plurals.label_alert_hours_ago, elapsed.value)
        is Elapsed.Days -> quantity(R.plurals.label_device_days_ago, elapsed.value)
    }

    private fun quantity(resId: Int, value: Long): String =
        resources.getQuantityString(resId, value.toInt(), value.toInt())

    private companion object {
        /** The badge's shade, as on the alert rows (AlertCardViews). DESIGN: Jul */
        const val BADGE_ALPHA = 0x29
    }
}
