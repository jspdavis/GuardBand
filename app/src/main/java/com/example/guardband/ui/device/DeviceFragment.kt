package com.example.guardband.ui.device

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.guardband.R
import com.example.guardband.ui.alert.AlertFormatting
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
import kotlin.math.roundToInt

/**
 * Device tab (the Profile tab until 2026-10-27), from the Stitch device
 * mockups (2026-12-12): the account header, the band's picture, the band card
 * (Pair a band when no band is worn; else the last report, the Paired chip,
 * the Reporting strip with the battery, and Switch to a new band) and the
 * Connected account list. See [DeviceViewModel] for where each value comes
 * from.
 *
 * **It adds no listener.** It hands [DeviceViewModel] the state of the two
 * host-scoped ViewModels that already read the data: [AlertViewModel] (the
 * band's reports) and [ContactsViewModel] (the account's own number). It never
 * collects their events, which belong to their own screens.
 *
 * Nothing on this screen shows a coordinate, or a place.
 *
 * The band's picture (`fl_device_band_viewer`) is a [BandViewer], visual only.
 * **A tap on it focuses it** (2026-12-15): its space grows to most of the
 * visible page ([FOCUSED_SHARE]) while the page scrolls to keep it centred,
 * so the header and the band card are pushed aside; another tap, or Back,
 * puts it back. Coming back to the tab finds it at rest.
 *
 * View ids: ib_device_settings, ib_device_notifications, tv_device_title,
 * ll_device_header, iv_device_avatar, tv_device_avatar_initials,
 * tv_device_name, tv_device_email, sv_device, fl_device_band_viewer, card_device_band,
 * tv_device_band_name, tv_device_band_status, ll_device_paired_chip,
 * progress_device_band, ll_device_band_strip, view_device_reporting_dot,
 * tv_device_reporting, iv_device_battery_icon, tv_device_battery,
 * btn_device_pair (only while Unpaired), btn_device_switch (only while
 * Paired), card_device_account, tv_device_sign_in_method,
 * tv_device_verification, ll_device_google_chip, row_device_display_name,
 * tv_device_display_name, row_device_phone, tv_device_phone.
 *
 * The two editors are Stitch dialogs (2026-12-12) that draw their own card:
 * `dialog_display_name.xml` (ib_display_name_close, til_display_name,
 * et_display_name, btn_display_name_cancel, btn_display_name_save) and
 * `dialog_own_phone.xml` (ib_own_phone_close, tv_own_phone_note,
 * til_own_phone, et_own_phone, btn_own_phone_cancel, btn_own_phone_save).
 */
class DeviceFragment : Fragment(R.layout.fragment_device) {

    private lateinit var avatarImage: AvatarImage
    private lateinit var tvName: TextView
    private lateinit var tvEmail: TextView
    private lateinit var tvBandStatus: TextView
    private lateinit var pairedChip: View
    private lateinit var progressBand: ProgressBar
    private lateinit var bandStrip: View
    private lateinit var reportingDot: View
    private lateinit var tvReporting: TextView
    private lateinit var ivBatteryIcon: ImageView
    private lateinit var tvBattery: TextView
    private lateinit var btnPair: View
    private lateinit var btnSwitch: View
    private lateinit var tvSignInMethod: TextView
    private lateinit var tvVerification: TextView
    private lateinit var googleChip: View
    private lateinit var rowDisplayName: View
    private lateinit var tvDisplayName: TextView
    private lateinit var rowPhone: View
    private lateinit var tvPhone: TextView

    /**
     * The band viewer at the top. The tab knows only the interface, not
     * whether frames or a 3D model are behind it. Active only while the tab
     * is on screen and resumed; released with the view.
     */
    private var bandViewer: BandViewer? = null

    private lateinit var scrollView: ScrollView
    private lateinit var bandFrame: FrameLayout
    /** Whether the band has been tapped large (see the class comment). */
    private var bandFocused = false
    private var bandAnimator: ValueAnimator? = null

    /**
     * Back puts a focused band back first. Added in onResume and removed in
     * onPause, so it is asked before the host's own Back (the Notifications
     * screen's pattern).
     */
    private val backToRest = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = setBandFocused(false, animate = true)
    }

    private val viewModel: DeviceViewModel by viewModels { DeviceViewModel.Factory }
    private val homeViewModel: HomeViewModel by activityViewModels { HomeViewModel.Factory }
    private val alertViewModel: AlertViewModel by activityViewModels { AlertViewModel.Factory }
    private val contactsViewModel: ContactsViewModel by activityViewModels { ContactsViewModel.Factory }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<View>(R.id.ib_device_settings)
            .setOnClickListener { homeViewModel.onSettingsClicked() }
        view.findViewById<View>(R.id.ib_device_notifications)
            .setOnClickListener { homeViewModel.onNotificationsClicked() }

        avatarImage = AvatarImage(
            view.findViewById(R.id.iv_device_avatar),
            view.findViewById(R.id.tv_device_avatar_initials)
        )
        tvName = view.findViewById(R.id.tv_device_name)
        tvEmail = view.findViewById(R.id.tv_device_email)
        tvBandStatus = view.findViewById(R.id.tv_device_band_status)
        pairedChip = view.findViewById(R.id.ll_device_paired_chip)
        progressBand = view.findViewById(R.id.progress_device_band)
        bandStrip = view.findViewById(R.id.ll_device_band_strip)
        reportingDot = view.findViewById(R.id.view_device_reporting_dot)
        tvReporting = view.findViewById(R.id.tv_device_reporting)
        ivBatteryIcon = view.findViewById(R.id.iv_device_battery_icon)
        tvBattery = view.findViewById(R.id.tv_device_battery)
        tvSignInMethod = view.findViewById(R.id.tv_device_sign_in_method)
        tvVerification = view.findViewById(R.id.tv_device_verification)
        googleChip = view.findViewById(R.id.ll_device_google_chip)
        rowDisplayName = view.findViewById(R.id.row_device_display_name)
        rowDisplayName.setOnClickListener { viewModel.onDisplayNameRowClicked() }
        tvDisplayName = view.findViewById(R.id.tv_device_display_name)
        rowPhone = view.findViewById(R.id.row_device_phone)
        rowPhone.setOnClickListener { viewModel.onPhoneRowClicked() }
        tvPhone = view.findViewById(R.id.tv_device_phone)

        // Both open onboarding's pair step. Pair a band is the upgrade path
        // too: a guardian pairs a band here and becomes a wearer. Switch to a
        // new band asks there before it replaces the worn band.
        btnPair = view.findViewById(R.id.btn_device_pair)
        btnSwitch = view.findViewById(R.id.btn_device_switch)
        val openPairing = View.OnClickListener {
            startActivity(OnboardingActivity.intent(requireContext(), OnboardingMode.PAIR))
        }
        btnPair.setOnClickListener(openPairing)
        btnSwitch.setOnClickListener(openPairing)

        scrollView = view.findViewById(R.id.sv_device)
        bandFrame = view.findViewById(R.id.fl_device_band_viewer)
        bandViewer = BandViewer.create(
            requireContext(),
            interactive = true,
            zoomEnabled = true
        ).also { viewer ->
            bandFrame.addView(
                viewer.view,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            viewer.view.setOnClickListener { setBandFocused(!bandFocused, animate = true) }
        }
        labelBandClick()
        // The page's height decides how large a focused band grows. Posted:
        // a new size asks for a layout, which may not be asked for during one.
        scrollView.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top == oldBottom - oldTop) return@addOnLayoutChangeListener
            scrollView.post {
                if (bandViewer == null) return@post
                bandViewer?.setLargestHeight(focusedBandHeight())
                if (bandFocused && bandAnimator == null) snapBandHeight()
            }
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
        if (!isHidden) {
            bandViewer?.resetView()
            setBandFocused(false, animate = false)
        }
        bandViewer?.setActive(!isHidden)
        requireActivity().onBackPressedDispatcher.addCallback(backToRest)
        updateBackToRest()
    }

    override fun onPause() {
        bandViewer?.setActive(false)
        backToRest.remove()
        super.onPause()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && isResumed) {
            bandViewer?.resetView()
        }
        if (hidden) setBandFocused(false, animate = false)
        bandViewer?.setActive(!hidden && isResumed)
        updateBackToRest()
    }

    override fun onDestroyView() {
        bandAnimator?.cancel()
        bandAnimator = null
        bandFocused = false
        backToRest.isEnabled = false
        bandViewer?.release()
        bandViewer = null
        avatarImage.dispose()
        super.onDestroyView()
    }

    // ── The band's focus ──────────────────────────────────────────────────

    private fun restingBandHeight(): Int =
        resources.getDimensionPixelSize(R.dimen.device_band_viewer_height)

    /** Most of the visible page, never less than at rest. */
    private fun focusedBandHeight(): Int =
        (scrollView.height * FOCUSED_SHARE).roundToInt().coerceAtLeast(restingBandHeight())

    private fun targetBandHeight(): Int =
        if (bandFocused) focusedBandHeight() else restingBandHeight()

    /**
     * Grows the band to most of the page, or puts it back, moving the page so
     * the band ends up centred (as near as the page's ends allow). Both the
     * height and the scroll follow one standard-curve animation, so the band
     * swells in place while the rest is pushed away.
     */
    private fun setBandFocused(focused: Boolean, animate: Boolean) {
        if (!::bandFrame.isInitialized) return
        bandFocused = focused
        updateBackToRest()
        bandAnimator?.cancel()
        bandAnimator = null
        if (!animate || scrollView.height == 0) {
            snapBandHeight()
            return
        }
        val fromHeight = bandFrame.height
        val toHeight = targetBandHeight()
        val fromScroll = scrollView.scrollY
        val toScroll = centredScroll(toHeight)
        if (fromHeight == toHeight && fromScroll == toScroll) return
        bandAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FOCUS_MS
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                setBandHeight(fromHeight + ((toHeight - fromHeight) * t).roundToInt())
                scrollView.scrollTo(0, fromScroll + ((toScroll - fromScroll) * t).roundToInt())
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (bandAnimator === animation) bandAnimator = null
                }
            })
            start()
        }
    }

    /** Straight to the height the focus asks for, no animation. */
    private fun snapBandHeight() {
        val height = targetBandHeight()
        setBandHeight(height)
        if (bandFocused) scrollView.post { scrollView.scrollTo(0, centredScroll(height)) }
    }

    private fun setBandHeight(px: Int) {
        val params = bandFrame.layoutParams
        if (params.height == px) return
        params.height = px
        bandFrame.layoutParams = params
    }

    /** The scroll that centres a band [bandHeight] tall, within the page once it is that tall. */
    private fun centredScroll(bandHeight: Int): Int {
        val content = scrollView.getChildAt(0) ?: return 0
        val contentHeight = content.height - bandFrame.height + bandHeight
        val maxScroll = (contentHeight + scrollView.paddingTop + scrollView.paddingBottom -
            scrollView.height).coerceAtLeast(0)
        val bandTop = content.top + bandFrame.top
        return (bandTop + bandHeight / 2 - scrollView.height / 2).coerceIn(0, maxScroll)
    }

    private fun updateBackToRest() {
        backToRest.isEnabled = bandFocused && !isHidden
        labelBandClick()
    }

    /** TalkBack says what a click on the band will do. */
    private fun labelBandClick() {
        val band = bandViewer?.view ?: return
        ViewCompat.replaceAccessibilityAction(
            band,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
            getString(
                if (bandFocused) R.string.action_band_viewer_restore
                else R.string.action_band_viewer_enlarge
            ),
            null
        )
    }

    private fun render(state: DeviceUiState) {
        tvName.text = state.header.name
        tvEmail.text = state.header.email

        when (val pairing = state.pairing) {
            DevicePairing.Loading -> renderBandsLoading()
            DevicePairing.Unpaired -> renderUnpaired()
            is DevicePairing.Paired -> renderBand(pairing.band)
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
        googleChip.isVisible = state.account.emailVerified && state.account.signInMethod.includesGoogle

        tvDisplayName.text = state.shownDisplayName
        rowDisplayName.isEnabled = !state.isSavingDisplayName
        tvPhone.text = state.ownPhone?.let { getString(R.string.label_device_phone, it) }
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
        val dialog = stitchDialog(content, R.id.ib_display_name_close, R.id.btn_display_name_cancel)
        content.findViewById<View>(R.id.btn_display_name_save).setOnClickListener {
            viewModel.onDisplayNameSubmitted(field.text?.toString().orEmpty())
            dialog.dismiss()
        }
        dialog.show()
    }

    /**
     * Save hands the field over as typed; an empty field removes the number,
     * and the helper says so while a number is stored (no Remove button since
     * the Stitch mockup, 2026-12-12).
     */
    private fun showPhoneEditor(phone: String?) {
        val content = layoutInflater.inflate(R.layout.dialog_own_phone, null)
        val field = content.findViewById<TextInputEditText>(R.id.et_own_phone)
        val layout = content.findViewById<TextInputLayout>(R.id.til_own_phone)
        field.setText(phone.orEmpty())
        layout.helperText = phoneHelper(phone, phone.orEmpty())
        field.doAfterTextChanged { layout.helperText = phoneHelper(phone, it?.toString().orEmpty()) }
        val dialog = stitchDialog(content, R.id.ib_own_phone_close, R.id.btn_own_phone_cancel)
        content.findViewById<View>(R.id.btn_own_phone_save).setOnClickListener {
            viewModel.onPhoneSubmitted(field.text?.toString().orEmpty())
            dialog.dismiss()
        }
        dialog.show()
    }

    /** Under the number: Save removes it, while one is stored and the field is empty; else the contact editor's helper. */
    private fun phoneHelper(stored: String?, typed: String): String =
        if (stored != null && typed.isBlank()) getString(R.string.label_own_phone_empty_removes)
        else ContactDialogs.phoneHelper(requireContext(), typed)

    /**
     * A dialog on [content], which draws its own card (bg_dialog_card), as the
     * Safety tab's dialogs do; [closeId] and [cancelId] dismiss it.
     */
    private fun stitchDialog(content: View, closeId: Int, cancelId: Int): AlertDialog {
        val dialog = MaterialAlertDialogBuilder(requireContext()).setView(content).create()
        content.findViewById<View>(closeId).setOnClickListener { dialog.dismiss() }
        content.findViewById<View>(cancelId).setOnClickListener { dialog.dismiss() }
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        return dialog
    }

    /** Which band the account wears is not known yet: the card's own spinner. */
    private fun renderBandsLoading() {
        tvBandStatus.text = ""
        pairedChip.isVisible = false
        progressBand.isVisible = true
        bandStrip.isVisible = false
        btnPair.isVisible = false
        btnSwitch.isVisible = false
    }

    /** No band worn: "No band paired yet" and Pair a band, nothing else. */
    private fun renderUnpaired() {
        tvBandStatus.setText(R.string.label_device_no_band)
        pairedChip.isVisible = false
        progressBand.isVisible = false
        bandStrip.isVisible = false
        btnPair.isVisible = true
        btnSwitch.isVisible = false
    }

    /**
     * A band worn: its last report under the name (or why there is none), the
     * Paired chip, the strip once it has reported, and Switch to a new band.
     */
    private fun renderBand(band: BandCard) {
        pairedChip.isVisible = true
        btnPair.isVisible = false
        btnSwitch.isVisible = true
        progressBand.isVisible = band.isLoading && !band.hasReported

        tvBandStatus.text = when {
            band.hasReported -> band.lastSeen?.let { getString(R.string.label_device_status_last_seen, agoText(it)) }
                ?: getString(R.string.label_device_status_last_seen_unknown)
            band.errorMessage != null -> band.errorMessage
            band.showsNoData -> getString(R.string.label_device_no_reports)
            else -> ""
        }

        bandStrip.isVisible = band.hasReported
        if (band.hasReported) {
            renderReporting(band)
            renderBattery(band)
        }
    }

    /** The dot and its word: green "Reporting" (under 180 s, BandReport), else grey "Not reporting". */
    private fun renderReporting(band: BandCard) {
        val context = requireContext()
        reportingDot.backgroundTintList = ColorStateList.valueOf(
            context.getColor(if (band.isReporting) R.color.brand_primary else R.color.offline)
        )
        tvReporting.setText(
            if (band.isReporting) R.string.label_device_status_reporting
            else R.string.label_device_status_quiet
        )
    }

    /** The alert rows' battery symbol; orange at 20% or below. Hidden until the band reports one. */
    private fun renderBattery(band: BandCard) {
        val battery = band.battery
        ivBatteryIcon.isVisible = battery != null
        tvBattery.isVisible = battery != null
        if (battery == null) return
        val context = requireContext()
        val color = context.getColor(if (band.isBatteryLow) R.color.alert_low_battery else R.color.brand_primary_dark)
        ivBatteryIcon.setImageResource(AlertFormatting.batteryIcon(battery))
        ivBatteryIcon.imageTintList = ColorStateList.valueOf(color)
        tvBattery.text = getString(
            if (battery.isCharging) R.string.label_alert_battery_level_charging
            else R.string.label_alert_battery_level,
            battery.percent
        )
        tvBattery.setTextColor(color)
        tvBattery.contentDescription = getString(
            if (battery.isCharging) R.string.label_alert_battery_charging
            else R.string.label_alert_battery,
            battery.percent
        )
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
        /** A focused band's share of the visible page: the rest peeks above and below. */
        const val FOCUSED_SHARE = 0.78f
        const val FOCUS_MS = 380L
    }
}
