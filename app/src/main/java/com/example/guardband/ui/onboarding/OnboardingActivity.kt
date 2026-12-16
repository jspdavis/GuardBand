package com.example.guardband.ui.onboarding

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.InviteCode
import com.example.guardband.data.repository.SafetyContactRules
import com.example.guardband.ui.bandviewer.BandViewer
import com.example.guardband.ui.contacts.ContactAdapter
import com.example.guardband.ui.contacts.ContactDialogs
import com.example.guardband.ui.contacts.PhoneContactPicker
import com.example.guardband.ui.home.HomeActivity
import com.example.guardband.ui.notifications.AlertNotificationPrefs
import com.example.guardband.ui.notifications.AlertOfferDialog
import com.example.guardband.ui.notifications.AlertWatch
import com.example.guardband.utils.MockSenderLink
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.launch

/**
 * Onboarding: one screen, one step at a time ([OnboardingScreen]), driven by
 * [OnboardingViewModel]. Opened three ways ([OnboardingMode]): by the Home gate
 * (task cleared; Done goes to Home, which checks again), from the Device tab's
 * Pair a band, and for a waiting `/join` link once the tabs are open (both
 * over the tabs; Done returns to them).
 *
 * The layout is the Stitch mockups' (2026-12-11): a top bar with the round
 * back arrow ([OnboardingBackArrow] decides when it shows) and the step's
 * caption, a centred heading (start-aligned on the phone and contacts steps),
 * each step's content, and its buttons in the footer. The gate mode ends on
 * "You're all set" ([OnboardingScreen.DONE]), a green hero over the rest.
 *
 * View ids: btn_onboarding_back, tv_onboarding_step, sv_onboarding,
 * space_onboarding_top, iv_onboarding_badge, tv_onboarding_title,
 * tv_onboarding_subtitle, progress_onboarding, ll_onboarding_failed,
 * btn_onboarding_retry, ll_onboarding_role (iv_onboarding_band),
 * ll_onboarding_role_actions, btn_onboarding_role_wearer,
 * btn_onboarding_role_guardian, ll_onboarding_phone, et_onboarding_phone,
 * ll_onboarding_phone_actions, btn_onboarding_phone_continue,
 * btn_onboarding_phone_skip, ll_onboarding_pair, btn_onboarding_scan_band,
 * et_onboarding_band_id,
 * btn_onboarding_mock_band, ll_onboarding_mock_tools,
 * btn_onboarding_reset_mock_band, btn_onboarding_open_mock_sender,
 * ll_onboarding_pair_actions, btn_onboarding_pair, ll_onboarding_invite,
 * tv_onboarding_invite_code, tv_onboarding_invite_help,
 * tv_onboarding_invite_alerts (guardians need alert notifications, static),
 * ll_onboarding_invite_actions, btn_onboarding_share,
 * btn_onboarding_invite_create, btn_onboarding_invite_done,
 * ll_onboarding_contacts, tv_onboarding_contacts_count,
 * ll_onboarding_contacts_empty, rv_onboarding_contacts,
 * ll_onboarding_contacts_banner, tv_onboarding_contacts_banner,
 * tv_onboarding_contacts_privacy, ll_onboarding_contacts_actions,
 * btn_onboarding_contacts_add, btn_onboarding_contacts_done,
 * ll_onboarding_join, fl_onboarding_join_code (ll_onboarding_join_boxes:
 * tv_onboarding_join_box_1 to _8, under et_onboarding_join_code, an
 * [InviteCodeField]), tv_onboarding_join_sharing
 * (who sees the phone number, static), tv_onboarding_join_already_member,
 * ll_onboarding_join_actions, btn_onboarding_join, btn_onboarding_join_skip,
 * tv_onboarding_error, progress_onboarding_busy, space_onboarding_bottom,
 * cl_onboarding_done, tv_onboarding_done_title, tv_onboarding_done_subtitle,
 * btn_onboarding_done_continue.
 *
 * The replace-band dialog ([OnboardingUiState.confirmReplaceBand], 2026-12-10)
 * and the alert-notifications offer ([OnboardingUiState.alertOffer],
 * 2026-12-11) are MaterialAlertDialogs with no layout of their own.
 *
 * Light or dark: the gate mode is sign-up, so it runs as
 * [OnboardingGateActivity], always light; every other mode is opened from
 * a tab and follows the theme. [intent] picks the class.
 */
open class OnboardingActivity : AppCompatActivity() {

    private val viewModel: OnboardingViewModel by viewModels { OnboardingViewModel.Factory }

    private val mode: OnboardingMode
        get() = OnboardingMode.entries.find { it.name == intent.getStringExtra(OnboardingViewModel.EXTRA_MODE) }
            ?: OnboardingMode.GATE

    private lateinit var backButton: View
    private lateinit var stepCaption: TextView
    private lateinit var topSpace: View
    private lateinit var badge: ImageView
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var progress: View
    private lateinit var busyProgress: View
    private lateinit var error: TextView
    private lateinit var panels: Map<OnboardingScreen, List<View>>

    /**
     * The role step's band: the Device tab's 3D model, still (2026-12-15), made
     * the first time the step shows and drawn only while it shows. Null where
     * the model cannot load; `iv_onboarding_band` (art_band) shows then.
     */
    private var roleBand: BandViewer? = null
    private var roleBandTried = false
    private var roleShowing = false
    private lateinit var done: View
    private lateinit var bandId: TextInputEditText
    private lateinit var phone: TextInputEditText
    private lateinit var joinCode: InviteCodeField
    private lateinit var inviteCode: TextView
    private lateinit var shareButton: MaterialButton
    private lateinit var inviteCreate: MaterialButton
    private lateinit var inviteDone: MaterialButton
    private lateinit var inviteHelp: View
    private lateinit var inviteAlerts: View
    private lateinit var mockBandButton: MaterialButton
    private lateinit var mockTools: View
    private lateinit var contactsCount: TextView
    private lateinit var contactsEmpty: View
    private lateinit var contactsList: View
    private lateinit var contactsBanner: View
    private lateinit var contactsBannerText: TextView
    private lateinit var contactsDone: MaterialButton
    private lateinit var contactsAdd: View
    private lateinit var joinButton: View
    private lateinit var alreadyMember: TextView
    private lateinit var contactAdapter: ContactAdapter
    private lateinit var buttons: List<View>

    /** The alert-notifications offer ([OnboardingUiState.alertOffer]), shared with the Home host. */
    private val alertOfferDialog by lazy {
        AlertOfferDialog(
            activity = this,
            askedBefore = { AlertNotificationPrefs.from(this).permissionRequested },
            onAccepted = viewModel::onAlertOfferAccepted,
            onDismissed = viewModel::onAlertOfferDismissed
        )
    }

    /** Whether the status bar is in the hero's green, for "You're all set". */
    private var statusBarHero = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)

        backButton = findViewById(R.id.btn_onboarding_back)
        stepCaption = findViewById(R.id.tv_onboarding_step)
        topSpace = findViewById(R.id.space_onboarding_top)
        badge = findViewById(R.id.iv_onboarding_badge)
        title = findViewById(R.id.tv_onboarding_title)
        subtitle = findViewById(R.id.tv_onboarding_subtitle)
        progress = findViewById(R.id.progress_onboarding)
        busyProgress = findViewById(R.id.progress_onboarding_busy)
        error = findViewById(R.id.tv_onboarding_error)
        done = findViewById(R.id.cl_onboarding_done)
        bandId = findViewById(R.id.et_onboarding_band_id)
        phone = findViewById(R.id.et_onboarding_phone)
        joinCode = findViewById(R.id.et_onboarding_join_code)
        joinCode.bindBoxes(JOIN_CODE_BOXES.map { findViewById<TextView>(it) })
        inviteCode = findViewById(R.id.tv_onboarding_invite_code)
        shareButton = findViewById(R.id.btn_onboarding_share)
        inviteCreate = findViewById(R.id.btn_onboarding_invite_create)
        inviteDone = findViewById(R.id.btn_onboarding_invite_done)
        inviteHelp = findViewById(R.id.tv_onboarding_invite_help)
        inviteAlerts = findViewById(R.id.tv_onboarding_invite_alerts)
        mockBandButton = findViewById(R.id.btn_onboarding_mock_band)
        mockTools = findViewById(R.id.ll_onboarding_mock_tools)
        contactsCount = findViewById(R.id.tv_onboarding_contacts_count)
        contactsEmpty = findViewById(R.id.ll_onboarding_contacts_empty)
        contactsList = findViewById(R.id.rv_onboarding_contacts)
        contactsBanner = findViewById(R.id.ll_onboarding_contacts_banner)
        contactsBannerText = findViewById(R.id.tv_onboarding_contacts_banner)
        contactsDone = findViewById(R.id.btn_onboarding_contacts_done)
        joinButton = findViewById(R.id.btn_onboarding_join)
        alreadyMember = findViewById(R.id.tv_onboarding_join_already_member)
        // The Safety tab's rows, remove only; the confirmation is its dialog too.
        contactAdapter = ContactAdapter(
            onEditClicked = null,
            onDeleteClicked = ::confirmRemove
        )
        findViewById<RecyclerView>(R.id.rv_onboarding_contacts).adapter = contactAdapter
        // Each step: its content in the body, its buttons in the footer.
        val views = { ids: IntArray -> ids.map { findViewById<View>(it) } }
        panels = mapOf(
            OnboardingScreen.FAILED to views(intArrayOf(R.id.ll_onboarding_failed)),
            OnboardingScreen.ROLE to views(intArrayOf(R.id.ll_onboarding_role, R.id.ll_onboarding_role_actions)),
            OnboardingScreen.PHONE to views(intArrayOf(R.id.ll_onboarding_phone, R.id.ll_onboarding_phone_actions)),
            OnboardingScreen.PAIR_BAND to views(intArrayOf(R.id.ll_onboarding_pair, R.id.ll_onboarding_pair_actions)),
            OnboardingScreen.INVITE to views(intArrayOf(R.id.ll_onboarding_invite, R.id.ll_onboarding_invite_actions)),
            OnboardingScreen.CONTACTS to views(intArrayOf(R.id.ll_onboarding_contacts, R.id.ll_onboarding_contacts_actions)),
            OnboardingScreen.JOIN to views(intArrayOf(R.id.ll_onboarding_join, R.id.ll_onboarding_join_actions))
        )

        val click = { id: Int, action: () -> Unit ->
            findViewById<View>(id).also { it.setOnClickListener { action() } }
        }
        buttons = listOf(
            click(R.id.btn_onboarding_back) { onBackPressedDispatcher.onBackPressed() },
            click(R.id.btn_onboarding_retry, viewModel::onRetryClicked),
            click(R.id.btn_onboarding_role_wearer) { viewModel.onRoleChosen(UserRole.WEARER) },
            click(R.id.btn_onboarding_role_guardian) { viewModel.onRoleChosen(UserRole.GUARDIAN) },
            click(R.id.btn_onboarding_phone_continue, viewModel::onPhoneContinueClicked),
            click(R.id.btn_onboarding_phone_skip, viewModel::onPhoneSkipClicked),
            click(R.id.btn_onboarding_pair, viewModel::onPairClicked),
            click(R.id.btn_onboarding_scan_band, viewModel::onScanBandClicked),
            click(R.id.btn_onboarding_mock_band, viewModel::onUseMockBandClicked),
            click(R.id.btn_onboarding_reset_mock_band, viewModel::onResetMockBandClicked),
            click(R.id.btn_onboarding_open_mock_sender, viewModel::onOpenMockSenderClicked),
            click(R.id.btn_onboarding_share, viewModel::onShareInviteClicked),
            click(R.id.btn_onboarding_invite_create, viewModel::onCreateInviteClicked),
            click(R.id.btn_onboarding_invite_done, viewModel::onInviteDoneClicked),
            click(R.id.btn_onboarding_contacts_done, viewModel::onContactsDoneClicked),
            click(R.id.btn_onboarding_join, viewModel::onJoinClicked),
            click(R.id.btn_onboarding_join_skip, viewModel::onSkipJoinClicked),
            click(R.id.btn_onboarding_done_continue, viewModel::onAllSetContinueClicked)
        )
        // Off while busy, and also at 3 contacts: rendered on its own. It
        // opens the shared editor, which offers the picker too.
        contactsAdd = click(R.id.btn_onboarding_contacts_add, viewModel::onTypeContactClicked)

        // Seeded once from state, then the fields are the source of what is typed.
        val initial = viewModel.uiState.value
        bandId.setText(initial.bandIdText)
        joinCode.setText(initial.joinCode)
        bandId.doAfterTextChanged { viewModel.onBandIdChanged(it?.toString().orEmpty()) }
        phone.setText(initial.phoneText)
        phone.doAfterTextChanged { viewModel.onPhoneChanged(it?.toString().orEmpty()) }
        // Shown as XXXX-XXXX while it is typed (InviteCode.asTyped). Setting the
        // tidied text runs this once more, with nothing left to change.
        joinCode.doAfterTextChanged { editable ->
            val typed = editable?.toString().orEmpty()
            val shown = InviteCode.asTyped(typed)
            if (shown != typed) {
                joinCode.setText(shown)
                joinCode.setSelection(shown.length)
            } else {
                viewModel.onJoinCodeChanged(shown)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!viewModel.onBack()) finish()
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.uiState.collect(::render) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.events.collect(::handleEvent) }
        }
    }

    /** How a step's heading reads: its words, caption, badge and alignment. */
    private data class Heading(
        @StringRes val title: Int,
        @StringRes val subtitle: Int?,
        @StringRes val caption: Int,
        @DrawableRes val badge: Int? = null,
        val centred: Boolean = true,
        @ColorRes val titleColor: Int = R.color.text_primary
    )

    private fun headingOf(screen: OnboardingScreen): Heading = when (screen) {
        OnboardingScreen.CHECKING, OnboardingScreen.FAILED, OnboardingScreen.DONE ->
            Heading(R.string.title_onboarding_checking, null, R.string.onboarding_step_account)
        OnboardingScreen.ROLE ->
            Heading(R.string.title_onboarding_role, R.string.subtitle_onboarding_role, R.string.onboarding_step_account)
        OnboardingScreen.PHONE ->
            Heading(
                R.string.title_onboarding_phone, R.string.subtitle_onboarding_phone, R.string.label_mobile_number,
                centred = false, titleColor = R.color.brand_primary_dark
            )
        OnboardingScreen.PAIR_BAND ->
            Heading(R.string.title_onboarding_pair, R.string.subtitle_onboarding_pair, R.string.onboarding_step_pair, R.drawable.ic_watch)
        OnboardingScreen.INVITE ->
            Heading(R.string.title_onboarding_invite, R.string.subtitle_onboarding_invite, R.string.onboarding_step_invite, R.drawable.ic_group)
        OnboardingScreen.CONTACTS ->
            Heading(
                R.string.title_onboarding_contacts, R.string.subtitle_onboarding_contacts, R.string.onboarding_step_contacts,
                centred = false, titleColor = R.color.brand_primary_dark
            )
        OnboardingScreen.JOIN ->
            Heading(R.string.title_onboarding_join, R.string.subtitle_onboarding_join, R.string.onboarding_step_guardian, R.drawable.ic_safety)
    }

    private fun render(state: OnboardingUiState) {
        val heading = headingOf(state.screen)
        title.setText(heading.title)
        title.setTextColor(ContextCompat.getColor(this, heading.titleColor))
        subtitle.isVisible = heading.subtitle != null
        heading.subtitle?.let(subtitle::setText)
        val gravity = if (heading.centred) Gravity.CENTER_HORIZONTAL else Gravity.START
        title.gravity = gravity
        subtitle.gravity = gravity
        badge.isVisible = heading.badge != null
        heading.badge?.let(badge::setImageResource)
        stepCaption.setText(heading.caption)
        // The contacts step starts at the top, as its list grows down; the
        // role step too, with the band under the question (Stitch band_role,
        // 2026-12-12).
        topSpace.isVisible =
            state.screen != OnboardingScreen.CONTACTS && state.screen != OnboardingScreen.ROLE
        // INVISIBLE, not GONE, so the caption stays centred.
        backButton.visibility =
            if (OnboardingBackArrow.shown(mode, state.screen)) View.VISIBLE else View.INVISIBLE

        progress.isVisible = state.screen == OnboardingScreen.CHECKING
        panels.forEach { (screen, views) -> views.forEach { it.isVisible = screen == state.screen } }
        showRoleBand(state.screen == OnboardingScreen.ROLE)
        renderDone(state.screen == OnboardingScreen.DONE)

        busyProgress.isVisible = state.isBusy && state.screen != OnboardingScreen.CHECKING
        buttons.forEach { it.isEnabled = !state.isBusy }

        mockBandButton.isVisible = state.isMockBandAvailable
        mockTools.isVisible = state.isMockBandAvailable
        inviteCode.text = state.inviteCodeDisplay.orEmpty()
        // No code until "Create invite" is tapped (2026-12-10); then Share and Done.
        val hasCode = state.inviteCode != null
        inviteCode.isVisible = hasCode
        shareButton.isVisible = hasCode
        inviteCreate.isVisible = !hasCode
        inviteCreate.setText(
            if (state.errorMessage != null) R.string.btn_onboarding_retry else R.string.btn_onboarding_invite_create
        )
        inviteHelp.isVisible = hasCode
        inviteAlerts.isVisible = hasCode
        inviteDone.setText(if (hasCode) R.string.btn_onboarding_done else R.string.btn_onboarding_contacts_skip)

        renderContacts(state)

        // The mock band's id lands in the field when it is used.
        if (bandId.text?.toString() != state.bandIdText && !bandId.hasFocus()) bandId.setText(state.bandIdText)
        // The stored or suggested number lands in the field when the step opens.
        if (phone.text?.toString() != state.phoneText && !phone.hasFocus()) phone.setText(state.phoneText)

        error.isVisible = state.errorMessage != null
        error.text = state.errorMessage.orEmpty()

        // Already in the Circle this code is for: no Join, a line instead.
        joinButton.isVisible = state.alreadyMemberNotice == null
        alreadyMember.isVisible = state.alreadyMemberNotice != null
        alreadyMember.text = state.alreadyMemberNotice.orEmpty()

        renderReplaceDialog(state.confirmReplaceBand)
        alertOfferDialog.render(state.alertOffer)
    }

    /**
     * The contacts step: the count chip, the empty state or the list, and
     * the banner, which says how many more fit or, at the cap, why none does.
     */
    private fun renderContacts(state: OnboardingUiState) {
        val count = state.contacts.size
        val max = SafetyContactRules.MAX_CONTACTS
        contactsCount.text = getString(R.string.label_onboarding_contacts_count, count, max)
        contactAdapter.submitList(state.contactRows)
        contactsEmpty.isVisible = count == 0
        contactsList.isVisible = count > 0
        val block = state.contactsAddBlock
        contactsAdd.isEnabled = !state.isBusy && block == null
        contactsBanner.isVisible = block != null || count > 0
        contactsBannerText.text = when {
            block != null -> ContactAdapter.wordingOf(resources, block)
            count > 0 -> resources.getQuantityString(R.plurals.label_onboarding_contacts_more, max - count, max - count)
            else -> ""
        }
        contactsDone.setText(
            if (state.contactsButtonSkips) R.string.btn_onboarding_contacts_skip
            else R.string.btn_onboarding_contacts_continue
        )
    }

    /** "You're all set" covers the steps, with the status bar in the hero's green. */
    private fun renderDone(show: Boolean) {
        done.isVisible = show
        if (show == statusBarHero) return
        statusBarHero = show
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (show) {
            window.statusBarColor = ContextCompat.getColor(this, R.color.login_hero_start)
            controller.isAppearanceLightStatusBars = false
        } else {
            window.statusBarColor = ContextCompat.getColor(this, R.color.surface_bg)
            controller.isAppearanceLightStatusBars = resources.getBoolean(R.bool.theme_light_status_bar)
        }
    }

    override fun onResume() {
        super.onResume()
        roleBand?.setActive(roleShowing)
    }

    override fun onPause() {
        roleBand?.setActive(false)
        super.onPause()
    }

    /**
     * The role step's band, made on first show. It takes the picture's place:
     * the picture stays laid out, invisible, so the band gets its box (square,
     * up to onboarding_band_size) without a size of its own.
     */
    private fun showRoleBand(showing: Boolean) {
        if (showing == roleShowing) return
        roleShowing = showing
        if (showing && !roleBandTried) {
            roleBandTried = true
            roleBand = BandViewer.createModel(this)?.also { band ->
                band.view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                findViewById<FrameLayout>(R.id.ll_onboarding_role).addView(
                    band.view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                findViewById<View>(R.id.iv_onboarding_band).visibility = View.INVISIBLE
            }
        }
        roleBand?.setActive(showing && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    /**
     * The dialog goes with the Activity without counting as a Cancel, so a
     * recreated screen (a theme change) shows it again from state.
     */
    override fun onDestroy() {
        roleBand?.release()
        roleBand = null
        replaceDialog?.setOnDismissListener(null)
        replaceDialog?.dismiss()
        replaceDialog = null
        alertOfferDialog.release()
        super.onDestroy()
    }

    /** The open replace-band dialog, so a re-render never opens a second. */
    private var replaceDialog: AlertDialog? = null

    /**
     * Pairing another band ends the worn band's Circle: asked first. Cancel
     * and any other dismissal pair nothing; the ViewModel ignores the
     * dismissal that follows a confirm.
     */
    private fun renderReplaceDialog(show: Boolean) {
        if (!show) {
            replaceDialog?.dismiss()
            replaceDialog = null
            return
        }
        if (replaceDialog != null) return
        replaceDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_replace_band_title)
            .setMessage(R.string.dialog_replace_band_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.btn_replace_band) { _, _ -> viewModel.onReplaceBandConfirmed() }
            .setOnDismissListener {
                replaceDialog = null
                viewModel.onReplaceBandDismissed()
            }
            .show()
    }

    /** Registered before the Activity starts, as the Activity Result API requires. */
    private val askNotificationPermission: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onNotificationPermissionResult(granted)
        }

    private fun handleEvent(event: OnboardingEvent) {
        when (event) {
            OnboardingEvent.Finish -> leave()
            is OnboardingEvent.ShowMessage -> Toast.makeText(this, event.text, Toast.LENGTH_SHORT).show()
            is OnboardingEvent.ShowBriefMessage ->
                Snackbar.make(findViewById(android.R.id.content), event.text, Snackbar.LENGTH_LONG).show()
            // Debug builds only: the ViewModel sends it only when there is a mock band.
            OnboardingEvent.OpenMockSender -> startActivity(MockSenderLink.intent(packageName))
            is OnboardingEvent.ShowContactEditor ->
                ContactDialogs.showEditor(
                    this,
                    contact = event.contact,
                    onPickFromContacts = viewModel::onPickContactClicked,
                    onSave = viewModel::onContactSubmitted
                )
            OnboardingEvent.LaunchContactPicker -> launchPicker()
            OnboardingEvent.LaunchBandScanner -> bandScanner.scan()
            // Sent only when AlertWatch.canAskPermission said yes, so API 33+.
            OnboardingEvent.RequestNotificationPermission ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    askNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.onNotificationPermissionResult(granted = false)
                }
            // This screen is in the foreground, as starting the service needs.
            OnboardingEvent.StartAlertWatch -> AlertWatch.start(this)
            OnboardingEvent.OpenNotificationSettings ->
                try {
                    startActivity(AlertWatch.notificationSettingsIntent(this))
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(this, R.string.label_settings_alert_notifications_blocked, Toast.LENGTH_LONG).show()
                }
            is OnboardingEvent.ShareInvite -> {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, event.text)
                }
                startActivity(Intent.createChooser(send, getString(R.string.btn_onboarding_share)))
            }
        }
    }

    /** The band's QR code; registered before the Activity starts, like [pickContact]. */
    private val bandScanner = BandQrScanner(
        activity = this,
        prompt = R.string.prompt_onboarding_scan_band,
        onResult = { result -> viewModel.onBandScanned(result) }
    )

    /** Registered before the Activity starts, as the Activity Result API requires. */
    private val pickContact: ActivityResultLauncher<Unit> =
        registerForActivityResult(PhoneContactPicker.Contract()) { uri -> onPicked(uri) }

    private fun launchPicker() {
        try {
            pickContact.launch(Unit)
        } catch (e: ActivityNotFoundException) {
            viewModel.onPickerUnavailable()
        }
    }

    /** Only the name and the number leave here; the URI is dropped. */
    private fun onPicked(uri: Uri?) {
        if (uri == null) return
        val picked = PhoneContactPicker.read(contentResolver, uri)
        if (picked == null) viewModel.onPickFailed() else viewModel.onContactPicked(picked.name, picked.phone)
    }

    private fun confirmRemove(contact: EmergencyContact) {
        ContactDialogs.confirmDelete(this, contact) { viewModel.onRemoveContactConfirmed(contact.id) }
    }

    /**
     * The gate mode hands back to Home with the task cleared, so Home's gate
     * reads the account again and Back cannot return here. The other modes
     * were opened over the tabs and simply close.
     */
    private fun leave() {
        if (mode == OnboardingMode.GATE) {
            startActivity(
                Intent(this, HomeActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
            )
        }
        finish()
    }

    companion object {
        /** The join step's eight code boxes, in order (Stitch join_as_guardian). */
        private val JOIN_CODE_BOXES = listOf(
            R.id.tv_onboarding_join_box_1, R.id.tv_onboarding_join_box_2,
            R.id.tv_onboarding_join_box_3, R.id.tv_onboarding_join_box_4,
            R.id.tv_onboarding_join_box_5, R.id.tv_onboarding_join_box_6,
            R.id.tv_onboarding_join_box_7, R.id.tv_onboarding_join_box_8
        )

        /**
         * Opens onboarding in [mode]: the gate mode as the always-light
         * [OnboardingGateActivity], every other mode as this class.
         */
        fun intent(context: Context, mode: OnboardingMode): Intent =
            Intent(
                context,
                if (mode == OnboardingMode.GATE) OnboardingGateActivity::class.java
                else OnboardingActivity::class.java
            ).putExtra(OnboardingViewModel.EXTRA_MODE, mode.name)
    }
}
