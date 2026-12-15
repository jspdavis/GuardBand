package com.example.guardband.ui.track

import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.interpolator.view.animation.FastOutLinearInInterpolator
import androidx.interpolator.view.animation.LinearOutSlowInInterpolator
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.ui.alert.AlertEvent
import com.example.guardband.ui.alert.AlertFormatting
import com.example.guardband.ui.alert.AlertRow
import com.example.guardband.ui.alert.AlertViewModel
import com.example.guardband.ui.alert.OnIt
import com.example.guardband.ui.alert.OnItText
import com.example.guardband.ui.avatar.AvatarImage
import com.example.guardband.ui.contacts.ContactsViewModel
import com.example.guardband.ui.contacts.SafetySection
import com.example.guardband.ui.device.BandPosition
import com.example.guardband.ui.home.HomeViewModel
import com.example.guardband.ui.notifications.AlertReminder
import com.example.guardband.ui.onboarding.OnboardingActivity
import com.example.guardband.ui.onboarding.OnboardingMode
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDragHandleView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay

/**
 * Track tab (the default tab). **Status first (2026-12-06, docs/circles.md):**
 * the wearer's status card ([TrackUiState.wearerStatus]) is the headline,
 * with the check-in pill and the recent-alerts sheet, whose top lists the
 * Circle's members. The map (MapTiler tiles, see [MapTilerTileSource]) is
 * always shown (2026-12-07), but the band's face, its pins and the re-centre
 * button only while there is something to follow, a panic or a tracking
 * session ([TrackUiState.mapActive]); otherwise it is empty, on the default
 * Cebu view, with no label. Track always shows **one band**: the
 * account's own, or the wearer's in a Circle it guards ([TrackView]), picked
 * from the top pill's dropdown.
 *
 * View IDs, so the layout can be restyled without touching this file:
 * `track_root`, `track_map_view`, `view_track_top_scrim`,
 * `view_track_switcher_dot`, the switcher overlay `fl_track_switcher` (its
 * ids are listed in `view_track_switcher.xml`), the contact prompt
 * `card_track_contact_prompt` (`ll_track_contact_prompt`:
 * `tv_track_contact_prompt`, `btn_track_contact_prompt_add`,
 * `ib_track_contact_prompt_dismiss`), the alert reminder
 * `card_track_alert_reminder` (`ll_track_alert_reminder`:
 * `tv_track_alert_reminder`, `btn_track_alert_reminder`), `track_wearer_switcher` (`tv_wearer_name`),
 * `track_empty_view`, `track_navigate_button`,
 * `track_invite_button` (the invite plus, own band only),
 * `track_layers_button`, `track_checkin_pill` (a read-only status, not a
 * button), `track_map_attribution` and `track_map_attribution_info` (the map
 * credits and their ⓘ; see [MapAttribution]), `track_map_logo` (MapTiler's
 * logo, bottom left, never collapsed; white on a dark map, dark on a light
 * one, see [applyLayer]), `space_track_sheet_peek`,
 * `track_recent_alerts_panel` (its alerts' ids are listed on
 * [RecentAlertsPanel]; its two contents are `ll_track_sheet_circle`, with
 * `ll_track_circle_panel`, `tv_track_circle_members_title`,
 * `btn_track_circle_manage`, `rv_track_circle_avatars`,
 * `tv_track_circle_members_error` and the alerts, and
 * `ll_track_sheet_profile`: `fl_track_profile_panic_badge`,
 * `tv_track_profile_name`, `ll_track_profile_battery`
 * (`iv_track_profile_battery`, `tv_track_profile_battery`),
 * `tv_track_profile_place`, `ll_track_profile_chips`
 * (`ll_track_profile_status` with `view_track_profile_status_dot` and
 * `tv_track_profile_status`; `ll_track_profile_checkin` with
 * `tv_track_profile_checkin`), `card_track_profile_panic`
 * (`tv_track_profile_panic_title`, `tv_track_profile_panic_detail`,
 * `tv_track_profile_panic_badge`), `view_track_profile_actions_divider`,
 * `ll_track_profile_actions` (`btn_track_profile_view_alerts`,
 * `btn_track_profile_see_members`, `btn_track_profile_track_incident`)),
 * plus the top row's `ib_track_notifications` and `ib_track_settings`, both
 * at the top right since the Stitch mockups (2026-12-12).
 *
 * **Styled from the Stitch Track mockups (2026-12-12).** During an
 * unanswered panic ([TrackUiState.panicChrome]) the top fade, the pill's
 * dot and ring, the bell, the round controls, the signal stub and the
 * sheet's edge turn red ([renderPanicChrome]). The switcher is a sheet from
 * the top over a dim ([showSwitcher]), not a dropdown; it drops in and
 * goes back up with [SwitcherMotion] (2026-12-15). The dim cannot reach
 * the host's bottom bar, so [HomeViewModel.trackSwitcherOpen] has the host
 * dim the bar too, and a tap there closes the switcher (2026-12-12).
 *
 * Gear and bell forward to the shared [HomeViewModel], which asks the host to
 * show Settings or Notifications; the sheet's "See all" does the same for the
 * Alert history screen. The sheet's rows come from the host-scoped
 * [AlertViewModel], the same instance the history screen reads. Track has no
 * avatar since 2026-10-19; the Device tab (the Profile tab until
 * 2026-10-27) is reached from the bar.
 *
 * **The band's marker is a face** (2026-10-19): a round photo or initials in
 * a white ring with a pointer, drawn by [BandMarkerIcon] from
 * [TrackUiState.markerFace]. It is drawn when the face changes, not on every
 * position; a new position only moves the marker, as before.
 *
 * **Recent alerts are pins** (2026-10-27): small markers in the type's colour
 * where each of [TrackUiState.alertPins] happened, all in one [FolderOverlay]
 * at the bottom of the overlays, so the face is always drawn over them and
 * takes the tap first. A tap on a pin opens its label
 * ([TrackUiState.pinLabel], drawn by [AlertPinLabelWindow]); a tap anywhere
 * else closes it, seen by a pass-through overlay on top of everything that
 * never consumes the tap, so the face keeps its own tap behaviour. The pins'
 * alerts are the sheet's: this Fragment hands [AlertViewModel]'s list to
 * [TrackViewModel.onAlertsChanged], and opens no listener of its own.
 *
 * **Three of the four ways into an Incident view start here** (2026-10-27): a
 * panic row in the sheet, a panic pin, and "View incident" on the face's
 * bubble ([BandBubbleWindow]). All go to [HomeViewModel.onOpenIncident].
 *
 * **The round target button re-centres** (2026-10-27): a tap takes the map
 * back to the band's last known position and resumes following (D4),
 * zooming back in if the user had zoomed far out. It needs a fix, so it is
 * disabled without one. It used to open Google Maps on a tap (D6, removed
 * 2026-10-27) and re-centre on a long-press; its view id is still
 * `track_navigate_button`.
 *
 * **Recentring lives here, not in the ViewModel.** Where the camera is pointing
 * is view state, like a scroll offset: it survives nothing, means nothing to
 * the rest of the app, and [TrackViewModel] would have to model it only to hand
 * it straight back.
 *
 * Nothing here logs except one warning when the build has no MapTiler key.
 * The state carries the wearer's coordinates, and the tile URLs the key.
 */
class TrackFragment : Fragment(R.layout.fragment_track) {

    private lateinit var mapView: MapView
    private lateinit var tvEmpty: TextView
    private lateinit var btnNavigate: MaterialButton
    private lateinit var tvCheckIn: TextView
    private lateinit var cardWearerSwitcher: MaterialCardView
    private lateinit var tvWearerName: TextView
    private lateinit var switcherDot: View
    private lateinit var topScrim: View
    private lateinit var btnNotifications: MaterialButton
    private var lastState: TrackUiState? = null
    private var cardCheckIn: MaterialCardView? = null

    /**
     * When the signal stub shows (2026-12-12): a message from the band for
     * [SignalStubTimer.SHOW_MS], then it fades; something new brings it back.
     */
    private val stubTimer = SignalStubTimer()

    /** Runs when the stub's time is up. */
    private val stubTimeUp = Runnable { renderStubVisibility() }
    private var ivCheckInStatus: ImageView? = null
    private var flCheckInIndicator: View? = null
    private var tvCheckInLabel: TextView? = null
    private lateinit var recentAlerts: RecentAlertsPanel
    private lateinit var attribution: MapAttribution
    private lateinit var mapLogo: ImageView
    private lateinit var markerIcon: BandMarkerIcon

    // The emergency-contact prompt's card
    private lateinit var contactPrompt: View

    // The alert-notifications reminder (Batch B), which takes the prompt's slot
    private lateinit var alertReminder: View
    private lateinit var tvAlertReminder: TextView
    private lateinit var btnAlertReminder: TextView
    private lateinit var btnLayers: MaterialButton

    // The sheet's Circle panel: the members of the Circle behind the view
    private lateinit var spaceSheetPeek: View
    private lateinit var sheetPanel: MaterialCardView
    private lateinit var sheetHandle: BottomSheetDragHandleView
    private var sheetBehavior: BottomSheetBehavior<View>? = null
    private lateinit var llCirclePanel: View
    private lateinit var tvCircleMembersTitle: TextView
    private lateinit var tvCircleMembersError: TextView
    private lateinit var circleAvatarAdapter: CircleAvatarStripAdapter

    // The sheet per view (2026-12-11): the own band's content, or a guarded
    // wearer's profile card, and the invite plus over the map.
    private lateinit var btnInvite: MaterialButton
    private lateinit var llSheetCircle: View
    private lateinit var llSheetProfile: View
    private lateinit var llRecentAlertsHeader: View
    private lateinit var llRecentAlertsBody: View
    private lateinit var tvProfileName: TextView
    private lateinit var llProfileBattery: View
    private lateinit var ivProfileBattery: ImageView
    private lateinit var tvProfileBattery: TextView
    private lateinit var tvProfilePlace: TextView
    private lateinit var llProfileStatus: View
    private lateinit var viewProfileStatusDot: View
    private lateinit var tvProfileStatus: TextView
    private lateinit var llProfileCheckIn: View
    private lateinit var tvProfileCheckIn: TextView
    private lateinit var btnProfileSeeMembers: Button
    private lateinit var btnProfileViewAlerts: View
    private lateinit var btnProfileTrackIncident: View
    private lateinit var llProfileActions: View
    private lateinit var llProfileChips: View
    private lateinit var flProfilePanicBadge: View
    private lateinit var cardProfilePanic: View
    private lateinit var tvProfilePanicDetail: TextView
    private lateinit var viewProfileActionsDivider: View

    // The switcher: a sheet from the top over a dim (Stitch, 2026-12-12).
    private lateinit var switcherOverlay: View
    private lateinit var switcherScrim: View
    private lateinit var switcherCard: View

    /** The switcher is on its way up ([closeSwitcher]); it is still on screen. */
    private var switcherClosing = false
    private lateinit var switcherItems: LinearLayout
    private lateinit var tvSwitcherName: TextView
    private lateinit var btnSwitcherManage: View
    private val switcherAvatars = mutableListOf<AvatarImage>()

    /** Back closes the open switcher; enabled only while it is open. */
    private val switcherBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeSwitcher()
    }

    /**
     * The collapsed sheet's height in pixels, measured to where its first
     * hidden part starts ([measureSheetPeek]); 0 until the sheet has been
     * laid out, when the fixed peeks stand in.
     */
    private var sheetPeekPx = 0

    /** The panic look last applied ([renderPanicChrome]); null before the first. */
    private var appliedPanicChrome: Boolean? = null

    /**
     * The band the sheet was last rendered for, so it collapses to its peek
     * only when the band changes (a switch), never on any other update.
     * Null before the first band: the first one shown does not collapse a
     * sheet a restore brought back expanded.
     */
    private var sheetBandId: String? = null

    /**
     * Whether the map was last active ([TrackUiState.mapActive]), so the
     * camera goes back to the default view once, when it stops being. Null
     * before the first render of a view.
     */
    private var mapActive: Boolean? = null

    /** The marker's current picture, kept for a marker created after it arrives. */
    private var bandIcon: Drawable? = null

    private val viewModel: TrackViewModel by viewModels { TrackViewModel.Factory }
    private val homeViewModel: HomeViewModel by activityViewModels { HomeViewModel.Factory }

    /**
     * Host-scoped, so the panel and the Alert history screen share one
     * instance and one subscription. See [AlertViewModel].
     */
    private val alertViewModel: AlertViewModel by activityViewModels { AlertViewModel.Factory }

    /** Host-scoped too: the contact prompt reads its list, with no listener of its own. */
    private val contactsViewModel: ContactsViewModel by activityViewModels { ContactsViewModel.Factory }

    /** The band's one marker, created on the first fix. */
    private var marker: Marker? = null

    /** Where [marker] is, so a report that repeats its position redraws nothing. */
    private var markerLocation: Alert.Location? = null

    /**
     * "Last seen 2 hr ago" under a stale face ([TrackUiState.showStaleLabel],
     * 2026-12-11), a second marker drawn as text, and what it says and where,
     * so an unchanged label redraws nothing.
     */
    private var staleLabelMarker: Marker? = null
    private var staleLabelText: String? = null
    private var staleLabelLocation: Alert.Location? = null

    /** The alert pins, one folder at the bottom of the overlays, under the face. */
    private var pinFolder: FolderOverlay? = null

    /** The pins on the map now, by `sequenceId`, so a label finds its pin. */
    private val pinMarkers = mutableMapOf<Long, Marker>()

    /** The pins last drawn, so an unchanged list draws nothing. Null after a new view. */
    private var appliedPins: List<AlertPin>? = null

    /** The label last shown, so an unchanged one is not reopened. */
    private var appliedPinLabel: AlertPinLabel? = null

    /** The one label window the pins share. */
    private var pinLabelWindow: AlertPinLabelWindow? = null

    /** The face's bubble: "Your band", and "View incident" after a panic. */
    private var bandBubble: BandBubbleWindow? = null

    /**
     * Sees every single tap before any marker does, never consumes it, and
     * tells the ViewModel the map was tapped, which closes an open label. A
     * pin's own tap then reopens its label. Always the top overlay; the face
     * is added under it ([addUnderTapWatcher]).
     */
    private var tapWatcher: Overlay? = null

    /**
     * D4: whether new fixes still move the camera. True until the user pans or
     * zooms, and true again when they tap the re-centre button - so the map follows the
     * band by default but never fights someone who is looking somewhere else.
     */
    private var followBand = true

    /** So a later fix does not keep yanking the zoom back. */
    private var hasZoomedToFix = false

    /** The signal stub was tapped; [applyBandFocus] centres on the face once it is drawn. */
    private var pendingBandFocus = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Before the layout inflates: the MapView is built in onCreateView, and
        // a tile requested with the wrong user agent comes back as a "blocked"
        // image that then sits in the cache. See OsmdroidConfig.
        OsmdroidConfig.apply(requireContext())
    }

    /**
     * Track's views, and every row built later from this inflater, are
     * inflated with text 10% smaller than the rest of the app's
     * ([TrackTextScale], 2026-12-12).
     */
    override fun onGetLayoutInflater(savedInstanceState: Bundle?): LayoutInflater {
        val inflater = super.onGetLayoutInflater(savedInstanceState)
        return inflater.cloneInContext(TrackTextScale.wrap(inflater.context))
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        mapView            = view.findViewById(R.id.track_map_view)
        tvEmpty             = view.findViewById(R.id.track_empty_view)
        cardWearerSwitcher  = view.findViewById(R.id.track_wearer_switcher)
        tvWearerName        = view.findViewById(R.id.tv_wearer_name)
        btnNavigate         = view.findViewById(R.id.track_navigate_button)
        switcherDot         = view.findViewById(R.id.view_track_switcher_dot)
        topScrim            = view.findViewById(R.id.view_track_top_scrim)

        cardWearerSwitcher.setOnClickListener {
            lastState?.let { showSwitcher(it) }
        }

        // The switcher sheet: the dim and the open pill close it, its bell
        // and gear do what the top row's do, and Back closes it too.
        switcherOverlay = view.findViewById(R.id.fl_track_switcher)
        switcherScrim = view.findViewById(R.id.view_track_switcher_scrim)
        switcherCard = view.findViewById(R.id.card_track_switcher)
        switcherItems = view.findViewById(R.id.ll_circle_switcher_items)
        tvSwitcherName = view.findViewById(R.id.tv_track_switcher_name)
        btnSwitcherManage = view.findViewById(R.id.btn_switcher_manage_circle)
        switcherScrim.setOnClickListener { closeSwitcher() }
        view.findViewById<View>(R.id.card_track_switcher_pill).setOnClickListener { closeSwitcher() }
        view.findViewById<View>(R.id.btn_track_switcher_notifications).setOnClickListener {
            closeSwitcher()
            homeViewModel.onNotificationsClicked()
        }
        view.findViewById<View>(R.id.btn_track_switcher_settings).setOnClickListener {
            closeSwitcher()
            homeViewModel.onSettingsClicked()
        }
        view.findViewById<View>(R.id.btn_switcher_join_circle).setOnClickListener {
            closeSwitcher()
            viewModel.onJoinCircleClicked()
        }
        btnSwitcherManage.setOnClickListener {
            val state = lastState
            closeSwitcher()
            // The own band: its Circle (the first, in the old several-Circle
            // data); a guarded band: that Circle's.
            val owned = state?.ownedCircles?.firstOrNull()
            if (state?.selectedView is TrackView.Own && owned != null) {
                viewModel.onManageOwnedCircleClicked(owned.id)
            } else {
                viewModel.onManageCircleClicked()
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, switcherBack)

        // The emergency-contact prompt, its own small card since the status
        // card went (2026-12-07).
        contactPrompt = view.findViewById(R.id.card_track_contact_prompt)
        view.findViewById<View>(R.id.btn_track_contact_prompt_add)
            .setOnClickListener { homeViewModel.onContactsSummaryClicked() }
        view.findViewById<View>(R.id.ib_track_contact_prompt_dismiss)
            .setOnClickListener { viewModel.onContactPromptDismissed() }

        // The alert reminder (Batch B, 2026-12-11): the Home host's state,
        // shown on every view; a tap anywhere on it is the fix.
        alertReminder = view.findViewById(R.id.card_track_alert_reminder)
        tvAlertReminder = view.findViewById(R.id.tv_track_alert_reminder)
        btnAlertReminder = view.findViewById(R.id.btn_track_alert_reminder)
        alertReminder.setOnClickListener { homeViewModel.onAlertReminderClicked() }
        btnAlertReminder.setOnClickListener { homeViewModel.onAlertReminderClicked() }

        cardCheckIn        = view.findViewById<MaterialCardView>(R.id.card_track_checkin)
        cardCheckIn?.setOnClickListener { viewModel.onSignalClicked() }
        tvCheckIn          = view.findViewById(R.id.track_checkin_pill)
        ivCheckInStatus    = view.findViewById(R.id.iv_track_checkin_status)
        flCheckInIndicator = view.findViewById(R.id.fl_track_checkin_indicator)
        tvCheckInLabel     = view.findViewById(R.id.tv_track_checkin_label)

        spaceSheetPeek = view.findViewById(R.id.space_track_sheet_peek)
        sheetPanel = view.findViewById(R.id.track_recent_alerts_panel)
        sheetHandle = sheetPanel.findViewById(R.id.track_recent_alerts_drag_handle)
        sheetBehavior = runCatching { BottomSheetBehavior.from<View>(sheetPanel) }.getOrNull()
        llCirclePanel = sheetPanel.findViewById(R.id.ll_track_circle_panel)
        tvCircleMembersTitle = sheetPanel.findViewById(R.id.tv_track_circle_members_title)
        tvCircleMembersError = sheetPanel.findViewById(R.id.tv_track_circle_members_error)

        // A tap on a member opens the Safety tab, where the Circle is
        // managed: Track shows one band, so there is no member to focus on.
        circleAvatarAdapter = CircleAvatarStripAdapter { viewModel.onManageCircleClicked() }
        sheetPanel.findViewById<RecyclerView>(R.id.rv_track_circle_avatars).adapter = circleAvatarAdapter
        sheetPanel.findViewById<Button>(R.id.btn_track_circle_manage)
            .setOnClickListener { viewModel.onManageCircleClicked() }

        // The sheet per view (2026-12-11).
        llSheetCircle = sheetPanel.findViewById(R.id.ll_track_sheet_circle)
        llSheetProfile = sheetPanel.findViewById(R.id.ll_track_sheet_profile)
        llRecentAlertsHeader = sheetPanel.findViewById(R.id.ll_track_recent_alerts_header)
        llRecentAlertsBody = sheetPanel.findViewById(R.id.ll_track_recent_alerts_body)
        tvProfileName = sheetPanel.findViewById(R.id.tv_track_profile_name)
        llProfileBattery = sheetPanel.findViewById(R.id.ll_track_profile_battery)
        ivProfileBattery = sheetPanel.findViewById(R.id.iv_track_profile_battery)
        tvProfileBattery = sheetPanel.findViewById(R.id.tv_track_profile_battery)
        tvProfilePlace = sheetPanel.findViewById(R.id.tv_track_profile_place)
        llProfileStatus = sheetPanel.findViewById(R.id.ll_track_profile_status)
        viewProfileStatusDot = sheetPanel.findViewById(R.id.view_track_profile_status_dot)
        tvProfileStatus = sheetPanel.findViewById(R.id.tv_track_profile_status)
        llProfileCheckIn = sheetPanel.findViewById(R.id.ll_track_profile_checkin)
        tvProfileCheckIn = sheetPanel.findViewById(R.id.tv_track_profile_checkin)
        btnProfileSeeMembers = sheetPanel.findViewById(R.id.btn_track_profile_see_members)
        btnProfileViewAlerts = sheetPanel.findViewById(R.id.btn_track_profile_view_alerts)
        btnProfileTrackIncident = sheetPanel.findViewById(R.id.btn_track_profile_track_incident)
        llProfileActions = sheetPanel.findViewById(R.id.ll_track_profile_actions)
        llProfileChips = sheetPanel.findViewById(R.id.ll_track_profile_chips)
        flProfilePanicBadge = sheetPanel.findViewById(R.id.fl_track_profile_panic_badge)
        cardProfilePanic = sheetPanel.findViewById(R.id.card_track_profile_panic)
        tvProfilePanicDetail = sheetPanel.findViewById(R.id.tv_track_profile_panic_detail)
        viewProfileActionsDivider = sheetPanel.findViewById(R.id.view_track_profile_actions_divider)
        // Either content's height changes with what it holds (chips, the
        // members strip, the font size), so the peek is measured after every
        // layout of the sheet.
        sheetPanel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            measureSheetPeek()
        }
        // View alerts: Alert history, which already follows the band Track shows.
        btnProfileViewAlerts.setOnClickListener { homeViewModel.onSeeAllAlertsClicked() }
        // Track incident (a panic): the panic's Incident view.
        btnProfileTrackIncident.setOnClickListener { viewModel.onViewIncidentClicked() }
        btnProfileSeeMembers.setOnClickListener {
            viewModel.onSeeMembersClicked()
            // Revealed members need the room: open the sheet to show them.
            if (viewModel.uiState.value.showProfileMembers) {
                sheetBehavior?.state = BottomSheetBehavior.STATE_EXPANDED
            }
        }
        btnInvite = view.findViewById(R.id.track_invite_button)
        btnInvite.setOnClickListener { viewModel.onInviteGuardianClicked() }

        recentAlerts = RecentAlertsPanel(
            sheetPanel,
            onSeeAll = { homeViewModel.onSeeAllAlertsClicked() },
            onRetry = { alertViewModel.onRetryClicked() },
            onOpenIncident = { homeViewModel.onOpenIncident(it) }
        )

        // MapTiler's required credits: shown now, then collapsed to an ⓘ.
        // The logo beside them stays.
        mapLogo = view.findViewById(R.id.track_map_logo)
        // The credits keep their own size: never under 10 sp (docs/osmdroid.md §4.6),
        // so Track's smaller text (TrackTextScale) is undone for them.
        val credits = view.findViewById<TextView>(R.id.track_map_attribution)
        credits.setTextSize(TypedValue.COMPLEX_UNIT_PX, TrackTextScale.unscaledPx(credits.textSize))
        attribution = MapAttribution(
            credits,
            view.findViewById(R.id.track_map_attribution_info),
            mapLogo
        )
        attribution.expand()

        markerIcon = BandMarkerIcon(requireContext(), viewLifecycleOwner) { icon ->
            bandIcon = icon
            marker?.let {
                it.icon = icon
                mapView.invalidate()
            }
        }

        setUpMap(savedInstanceState)

        btnNotifications = view.findViewById(R.id.ib_track_notifications)
        btnNotifications.setOnClickListener { homeViewModel.onNotificationsClicked() }
        view.findViewById<View>(R.id.ib_track_settings)
            .setOnClickListener { homeViewModel.onSettingsClicked() }
        btnLayers = view.findViewById(R.id.track_layers_button)
        btnLayers.setOnClickListener { showLayerPicker() }
        btnNavigate.setOnClickListener { onRecenter() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::render)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect(::handleEvent)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                homeViewModel.alertReminder.collect(::renderAlertReminder)
            }
        }
        // The host's dim over the bottom bar was tapped: close the switcher.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                homeViewModel.trackSwitcherOpen.collect { open -> if (!open) closeSwitcher() }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                alertViewModel.uiState.collect { state ->
                    recentAlerts.render(state)
                    // The pins come from the sheet's own list: no second listener.
                    viewModel.onAlertsChanged(
                        state.history,
                        loaded = !state.isLoading,
                        failed = state.errorMessage != null,
                        panicAcks = state.acks,
                        panicStatuses = state.statuses,
                        // Only names already found: Track asks the geocoder for nothing.
                        placeNames = state.placeNames
                    )
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                contactsViewModel.uiState.collect { state ->
                    viewModel.onContactsChanged(
                        loaded = !state.isLoading && !state.loadFailed,
                        count = state.contacts.size
                    )
                }
            }
        }
        // Collected here as well as on the history screen: each event reaches
        // one collector, and without this one a failure notice would wait in
        // the channel until the history screen first opened, then show late.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                alertViewModel.events.collect(::handleAlertEvent)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isHidden) mapView.onResume()
    }

    override fun onPause() {
        mapView.onPause()
        super.onPause()
    }

    /**
     * **A tab switch does not pause this Fragment.** The host shows and hides
     * tabs rather than replacing them (that is what keeps their state), and
     * `hide()` leaves the Fragment RESUMED - so without this, `onPause` was
     * never reached on the way to Contacts or Device and the map's overlays
     * kept running until Log Out. Paused and resumed by hand instead, the same
     * way the Device tab drives its band viewer.
     *
     * The camera, the zoom, the layer and every overlay are untouched: the
     * view is still there, so coming back is instant and shows exactly what
     * was left behind.
     */
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        // There is no map yet if this arrives before the view is built - a
        // restore the host hides on its way to another tab.
        if (view == null) return
        // Leaving Track takes a tapped signal off the map (TrackViewModel.onTrackHidden)
        // and closes the switcher.
        if (hidden) {
            viewModel.onTrackHidden()
            closeSwitcher(animate = false)
        } else {
            // Back on Track: the signal stub shows again, for its full time.
            stubTimer.reset()
            renderStubVisibility()
        }
        if (hidden) mapView.onPause() else if (isResumed) mapView.onResume()
    }

    /**
     * Where the camera was, so a view recreated under it (a theme change, say)
     * opens on the same place at the same zoom - drawing the tiles already
     * cached for that view instead of flying in from the default one. This is
     * view state, like a scroll offset, which is why it is saved here and not
     * in [TrackViewModel]; and it is saved in the instance state rather than
     * on disk, because a coordinate written to the phone would be the wearer's
     * location stored in a new place, which the Privacy Notice would have to
     * cover first.
     *
     * [followBand] and [hasZoomedToFix] go with it: restoring the camera but
     * not these would pull the map straight back to the band and undo the pan
     * the user had made.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (view == null) return
        val center = mapView.mapCenter
        outState.putDouble(STATE_CAMERA_LAT, center.latitude)
        outState.putDouble(STATE_CAMERA_LNG, center.longitude)
        outState.putDouble(STATE_CAMERA_ZOOM, mapView.zoomLevelDouble)
        outState.putBoolean(STATE_FOLLOW_BAND, followBand)
        outState.putBoolean(STATE_ZOOMED_TO_FIX, hasZoomedToFix)
    }

    /**
     * osmdroid holds a tile cache, a worker and overlay references, so the
     * MapView has to be detached by hand or the Fragment's view leaks with it.
     */
    override fun onDestroyView() {
        cardCheckIn?.removeCallbacks(stubTimeUp)
        cardCheckIn?.animate()?.cancel()
        // A new view starts with the stub shown.
        stubTimer.reset()
        // Detaches every overlay too: the face, the pin folder and each pin.
        releaseSwitcherAvatars()
        switcherBack.isEnabled = false
        switcherScrim.animate().cancel()
        switcherCard.animate().cancel()
        switcherClosing = false
        // A new view starts with the switcher closed: so must the host's dim.
        homeViewModel.onTrackSwitcherClosed()
        sheetPeekPx = 0
        appliedPanicChrome = null
        sheetBandId = null
        mapActive = null
        mapView.onDetach()
        pinLabelWindow?.onDetach()
        bandBubble?.onDetach()
        attribution.release()
        markerIcon.release()
        marker = null
        markerLocation = null
        staleLabelMarker = null
        staleLabelText = null
        staleLabelLocation = null
        bandIcon = null
        pinFolder = null
        pinMarkers.clear()
        appliedPins = null
        appliedPinLabel = null
        pinLabelWindow = null
        bandBubble = null
        tapWatcher = null
        sheetBehavior = null
        super.onDestroyView()
    }

    // ── Map ───────────────────────────────────────────────────────────────────

    private fun setUpMap(savedInstanceState: Bundle?) {
        // The tile source is set even without a key, so the MapView's default
        // (OSM's public server) is never used. A theme change recreates the
        // Fragment, which applies the selected layer again (see [applyLayer]).
        // The layout supplies its own round controls.
        MapTilerMap.prepare(mapView, TAG)

        // Back where the camera was, if this view replaces one that had a
        // camera (see onSaveInstanceState); D5's view - somewhere sensible to
        // look before the band has ever reported - only on a first open.
        if (savedInstanceState?.containsKey(STATE_CAMERA_LAT) == true) {
            mapView.controller.setZoom(savedInstanceState.getDouble(STATE_CAMERA_ZOOM, DEFAULT_ZOOM))
            mapView.controller.setCenter(
                GeoPoint(
                    savedInstanceState.getDouble(STATE_CAMERA_LAT),
                    savedInstanceState.getDouble(STATE_CAMERA_LNG)
                )
            )
            followBand = savedInstanceState.getBoolean(STATE_FOLLOW_BAND, true)
            hasZoomedToFix = savedInstanceState.getBoolean(STATE_ZOOMED_TO_FIX, false)
        } else {
            mapView.controller.setZoom(DEFAULT_ZOOM)
            mapView.controller.setCenter(GeoPoint(DEFAULT_LAT, DEFAULT_LNG))
        }

        // The selected base map (D7), applied now and again whenever it changes
        // (see render). Streets darkens with the theme; the other layers stay.
        applyLayer(viewModel.uiState.value.selectedLayer)

        // D4. ACTION_MOVE rather than a MapListener, because a listener cannot
        // tell the user's pan from the camera moves this screen makes itself.
        // A tap gives DOWN and UP only, so tapping the map keeps following.
        // A pan or a pinch is also what lets the credits collapse.
        mapView.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_MOVE) {
                followBand = false
                attribution.collapse()
            }
            false
        }

        // The alert pins at the bottom, so everything else, the face above
        // all, is drawn over them and takes a tap first. The tap watcher at
        // the top. Taps go to the top overlay first.
        pinFolder = FolderOverlay().also { mapView.overlays.add(0, it) }
        pinLabelWindow = AlertPinLabelWindow(mapView) { viewModel.onMapTapped() }
        bandBubble = BandBubbleWindow(mapView) { viewModel.onViewIncidentClicked() }
        tapWatcher = object : Overlay() {
            override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
                viewModel.onMapTapped()
                return false
            }
        }.also { mapView.overlays.add(it) }
    }

    /** Adds [overlay] over everything already drawn, but under [tapWatcher]. */
    private fun addUnderTapWatcher(overlay: Overlay) {
        val at = mapView.overlays.indexOf(tapWatcher)
        if (at < 0) mapView.overlays.add(overlay) else mapView.overlays.add(at, overlay)
    }

    /**
     * The base map the state asks for ([TrackUiState.selectedLayer]), with
     * its logo and loading grid ([MapTilerMap.applyLayer], shared with the
     * Incident view). Re-applied only when the layer changes (see [render])
     * so a no-op re-render does not reload the tiles.
     */
    private var appliedLayer: MapLayer? = null

    private fun applyLayer(layer: MapLayer) {
        MapTilerMap.applyLayer(mapView, mapLogo, layer)
        appliedLayer = layer
    }

    /**
     * D7: the map type picker bottom sheet dialog.
     * Displays a bottom sheet with preview thumbnails for Auto, Street, Satellite, Outdoor, and Topo.
     * Tapping an option switches the tile source immediately and highlights the card.
     */
    private fun showLayerPicker() {
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(
            requireContext(),
            R.style.ThemeOverlay_GuardBand_BottomSheetDialog
        )
        val dialogView = layoutInflater.inflate(R.layout.dialog_map_type, null)
        dialog.setContentView(dialogView)

        dialogView.findViewById<View>(R.id.btn_close_map_type)?.setOnClickListener {
            dialog.dismiss()
        }

        updateMapTypeSelection(dialogView, viewModel.uiState.value.selectedLayer)

        dialogView.findViewById<View>(R.id.item_layer_auto)?.setOnClickListener {
            viewModel.onLayerSelected(MapLayer.AUTO)
            updateMapTypeSelection(dialogView, MapLayer.AUTO)
        }
        dialogView.findViewById<View>(R.id.item_layer_street)?.setOnClickListener {
            viewModel.onLayerSelected(MapLayer.STREET)
            updateMapTypeSelection(dialogView, MapLayer.STREET)
        }
        dialogView.findViewById<View>(R.id.item_layer_satellite)?.setOnClickListener {
            viewModel.onLayerSelected(MapLayer.SATELLITE)
            updateMapTypeSelection(dialogView, MapLayer.SATELLITE)
        }
        dialogView.findViewById<View>(R.id.item_layer_outdoor)?.setOnClickListener {
            viewModel.onLayerSelected(MapLayer.OUTDOOR)
            updateMapTypeSelection(dialogView, MapLayer.OUTDOOR)
        }
        dialogView.findViewById<View>(R.id.item_layer_topo)?.setOnClickListener {
            viewModel.onLayerSelected(MapLayer.TOPO)
            updateMapTypeSelection(dialogView, MapLayer.TOPO)
        }

        dialog.show()
    }

    private fun updateMapTypeSelection(dialogView: View, selectedLayer: MapLayer) {
        val brandGreen = requireContext().getColor(R.color.brand_primary)
        val textPrimary = requireContext().getColor(R.color.text_primary)
        val strokeWidth = (2.5f * resources.displayMetrics.density).toInt()

        val items = listOf(
            Triple(MapLayer.AUTO, R.id.card_outer_layer_auto, R.id.tv_layer_auto),
            Triple(MapLayer.STREET, R.id.card_outer_layer_street, R.id.tv_layer_street),
            Triple(MapLayer.SATELLITE, R.id.card_outer_layer_satellite, R.id.tv_layer_satellite),
            Triple(MapLayer.OUTDOOR, R.id.card_outer_layer_outdoor, R.id.tv_layer_outdoor),
            Triple(MapLayer.TOPO, R.id.card_outer_layer_topo, R.id.tv_layer_topo),
        )

        for ((layer, cardId, textId) in items) {
            val card = dialogView.findViewById<com.google.android.material.card.MaterialCardView>(cardId) ?: continue
            val text = dialogView.findViewById<TextView>(textId) ?: continue
            val isSelected = layer == selectedLayer

            if (isSelected) {
                card.strokeWidth = strokeWidth
                card.setStrokeColor(android.content.res.ColorStateList.valueOf(brandGreen))
                text.setTextColor(brandGreen)
                text.typeface = androidx.core.content.res.ResourcesCompat.getFont(requireContext(), R.font.inter_semibold)
            } else {
                card.strokeWidth = 0
                card.setStrokeColor(android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT))
                text.setTextColor(textPrimary)
                text.typeface = androidx.core.content.res.ResourcesCompat.getFont(requireContext(), R.font.inter)
            }
        }
    }
    /**
     * D4, from a tap on the round re-centre button: back to the band's last
     * known position, and follow it again. Zoomed out past [FIX_ZOOM] - the
     * user wandered off to look at the wider area - it zooms back in to that
     * street-level view in the same animation; zoomed in closer, the zoom is
     * theirs and stays. With no fix, go back to D5's view (only reachable if
     * the button is ever left enabled without one; today it is disabled then).
     */
    private fun onRecenter() {
        followBand = true
        // Where the face is (a tapped signal's place included), not the
        // band's last report, which may be somewhere else.
        val location = viewModel.uiState.value.mapLocation
        if (location == null) {
            mapView.controller.animateTo(GeoPoint(DEFAULT_LAT, DEFAULT_LNG))
            mapView.controller.setZoom(DEFAULT_ZOOM)
        } else {
            val zoom = maxOf(mapView.zoomLevelDouble, FIX_ZOOM)
            mapView.controller.animateTo(
                GeoPoint(location.lat, location.lng), zoom, RECENTER_ANIMATION_MS
            )
            hasZoomedToFix = true
        }
    }

    private fun centerOn(location: Alert.Location) {
        mapView.controller.animateTo(GeoPoint(location.lat, location.lng))
        if (!hasZoomedToFix) {
            mapView.controller.setZoom(FIX_ZOOM)
            hasZoomedToFix = true
        }
    }

    /**
     * One marker, moved rather than re-added (D4). Its picture is set when it
     * is created and again only when [BandMarkerIcon] draws a new one; the
     * anchor is the pointer's tip, so the tip is on the band's position.
     *
     * **A position that has not changed costs nothing** (2026-11-24). This
     * runs on every state emission, which includes the 30 s staleness tick and
     * every alert that arrives, so moving the marker, animating the camera to
     * where it already is and redrawing the map unconditionally meant the map
     * re-animated twice a minute for a band standing still. Only a position
     * that is new, or the first one after the camera was restored without
     * having zoomed to a fix, touches the map.
     */
    private fun showFix(location: Alert.Location) {
        val bandMarker = marker ?: FaceMarker(mapView).also {
            bandIcon?.let { icon -> it.icon = icon }
            it.setAnchor(markerIcon.anchorU, markerIcon.anchorV)
            // The bubble opens over the ring, not over the halos round it.
            it.setInfoWindowAnchor(markerIcon.anchorU, markerIcon.infoAnchorV)
            it.title = getString(R.string.label_track_marker_title)
            // Its own bubble, for "View incident"; the tap still opens it as before.
            it.setInfoWindow(bandBubble)
            addUnderTapWatcher(it)
            marker = it
        }

        val moved = location != markerLocation
        if (!moved) return

        markerLocation = location
        bandMarker.position = GeoPoint(location.lat, location.lng)
        if (followBand) centerOn(location)
        mapView.invalidate()
    }

    private fun removeMarker() {
        removeStaleLabel()
        if (marker == null && markerLocation == null) return
        marker?.let { mapView.overlays.remove(it) }
        marker = null
        markerLocation = null
        mapView.invalidate()
    }

    /**
     * The band's face marker. Its picture is about 100 dp square, most of it
     * the soft halos ([BandMarkerIcon]), so a tap counts only on the face
     * itself: an alert pin under a halo stays reachable. The face is never
     * faded (2026-12-12): a stale one is grey in a grey ring.
     */
    private inner class FaceMarker(mapView: MapView) : Marker(mapView) {
        override fun hitTest(event: MotionEvent, mapView: MapView): Boolean {
            val tip = mapView.projection.toPixels(position, null)
            val dx = event.x - tip.x
            val dy = event.y - (tip.y - markerIcon.faceCenterAbovePx)
            val r = markerIcon.hitRadiusPx
            return dx * dx + dy * dy <= r * r
        }
    }

    /**
     * "Last seen 2 hr ago" under a stale face, or "Acknowledged · Last seen
     * 2 hr ago" under an acknowledged panic's amber one (2026-12-11), on a
     * light chip like the credits, so it reads on any base map. A plain text
     * marker: no bubble, and a tap on it does nothing. It ages on the
     * ViewModel's ticker, and is redrawn only when its words or its place
     * change. DESIGN: Jul
     */
    private fun renderStaleLabel(state: TrackUiState) {
        val location = state.mapLocation
        val acknowledged = state.showAcknowledgedLabel
        if (!(state.showStaleLabel || acknowledged) || location == null || marker == null) {
            removeStaleLabel()
            return
        }
        val elapsed = state.locatedElapsed?.let(::elapsedText)
        val text = when {
            acknowledged && elapsed != null -> getString(R.string.label_track_acknowledged_last_seen, elapsed)
            acknowledged -> getString(R.string.label_track_acknowledged_last_seen_unknown)
            elapsed != null -> getString(R.string.label_track_last_seen, elapsed)
            else -> getString(R.string.label_track_last_seen_unknown)
        }
        val label = staleLabelMarker ?: Marker(mapView).also {
            it.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_TOP)
            it.setInfoWindow(null)
            it.setOnMarkerClickListener { _, _ -> true }
            it.textLabelBackgroundColor = requireContext().getColor(R.color.map_attribution_bg)
            it.textLabelForegroundColor = requireContext().getColor(R.color.map_attribution_text)
            it.textLabelFontSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                STALE_LABEL_TEXT_SP * TrackTextScale.FACTOR,
                resources.displayMetrics
            ).toInt()
            addUnderTapWatcher(it)
            staleLabelMarker = it
        }
        if (text == staleLabelText && location == staleLabelLocation) return
        if (text != staleLabelText) {
            label.setTextIcon(text)
            label.title = text
            staleLabelText = text
        }
        label.position = GeoPoint(location.lat, location.lng)
        staleLabelLocation = location
        mapView.invalidate()
    }

    private fun removeStaleLabel() {
        val label = staleLabelMarker ?: return
        mapView.overlays.remove(label)
        staleLabelMarker = null
        staleLabelText = null
        staleLabelLocation = null
        mapView.invalidate()
    }

    // ── Rendering ─────────────────────────────────────────────────────────────

    /**
     * The alert reminder ([HomeViewModel.alertReminder]): the one wearer's
     * name, or "someone you look out for"; Open settings when the phone
     * blocks the app.
     */
    private fun renderAlertReminder(reminder: AlertReminder?) {
        alertReminder.isVisible = reminder != null
        if (reminder != null) {
            tvAlertReminder.text = if (reminder.wearerName.isEmpty()) {
                getString(R.string.label_track_alert_reminder_fallback)
            } else {
                getString(R.string.label_track_alert_reminder, reminder.wearerName)
            }
            btnAlertReminder.setText(
                if (reminder.blocked) R.string.btn_alert_offer_open_settings else R.string.btn_alert_offer_turn_on
            )
        }
        renderContactPrompt()
    }

    /** The contact prompt gives its slot to the alert reminder, and returns once it goes. */
    private fun renderContactPrompt() {
        contactPrompt.isVisible =
            lastState?.showContactPrompt == true && homeViewModel.alertReminder.value == null
    }

    private fun render(state: TrackUiState) {
        lastState = state
        renderPanicChrome(state.panicChrome)
        renderWearerSwitcher(state)
        renderContactPrompt()
        renderMapActive(state.bandOnMap)
        // D7: a layer change swaps the tile source. Done before markers so they
        // redraw on the new base map; applied only on change so a position-only
        // update never reloads the tiles.
        if (state.selectedLayer != appliedLayer) applyLayer(state.selectedLayer)
        renderEmptyView(state)
        renderSignal(state)
        renderStubVisibility()
        btnNavigate.isEnabled = state.navigateEnabled

        // Before showFix, so a marker created now gets the face. Draws nothing
        // when the face and its ring are the same as last time: red for an
        // unanswered panic, grey once stale (TrackUiState.pinStyle).
        markerIcon.bind(state.markerFace, BandMarkerIcon.RingStyle.of(state.pinStyle))
        // The band's last known position, however old (2026-12-11, notice
        // 1.7), or a tapped signal's place; nothing only when the band has
        // never sent coordinates (TrackUiState.mapLocation).
        val location = state.mapLocation
        if (location != null) showFix(location) else removeMarker()
        renderStaleLabel(state)

        renderSheet(state)
        // Pins before the label, which opens on one of them.
        renderPins(state.mapPins)
        renderPinLabel(state.mapPinLabel)
        bandBubble?.setIncidentAvailable(state.bandPanic != null)
        // After showFix, so the face exists to centre on and open.
        applyBandFocus()
    }

    /**
     * The signal stub's tap ([TrackEvent.ShowBandOnMap]): centre on the
     * band's face, zoomed to street level, and open its bubble ("View
     * incident" after a panic). Waits for a render that has the face, since
     * the event can arrive before the state that put it on the map.
     */
    private fun applyBandFocus() {
        if (!pendingBandFocus) return
        val location = lastState?.mapLocation ?: return
        val face = marker ?: return
        pendingBandFocus = false
        followBand = true
        val zoom = maxOf(mapView.zoomLevelDouble, FIX_ZOOM)
        mapView.controller.animateTo(GeoPoint(location.lat, location.lng), zoom, RECENTER_ANIMATION_MS)
        hasZoomedToFix = true
        face.showInfoWindow()
    }

    /**
     * The map is always shown (2026-12-07); this decides only where it looks.
     * When there is nothing to follow, the camera goes to the default Cebu
     * view, so an empty map is never left sitting over where the wearer last
     * was, and the next panic or tracking session zooms in to the band from
     * there. The first render of a quiet view does the same, which drops a
     * camera restored from a recreated view that had been on the band. The
     * re-centre button shows only while there is a band to centre on.
     */
    private fun renderMapActive(active: Boolean) {
        if (active == mapActive) return
        mapActive = active
        btnNavigate.isVisible = active
        if (!active) {
            followBand = true
            hasZoomedToFix = false
            mapView.controller.setZoom(DEFAULT_ZOOM)
            mapView.controller.setCenter(GeoPoint(DEFAULT_LAT, DEFAULT_LNG))
        }
    }

    /**
     * The sheet per view (2026-12-11): on the own band (or with no view) the
     * Circle's members and the recent alerts, as before; on a guarded band
     * the wearer's profile card, with the members only after See members and
     * the alerts behind View alerts. The invite plus shows on the own band
     * only ([TrackUiState.showInviteButton]). A band change collapses the
     * sheet to its peek; nothing else moves it.
     */
    private fun renderSheet(state: TrackUiState) {
        val profile = state.showProfileSheet
        llSheetProfile.isVisible = profile
        llSheetCircle.isVisible = !profile || state.showProfileMembers
        llRecentAlertsHeader.isVisible = !profile
        llRecentAlertsBody.isVisible = !profile
        btnInvite.isVisible = state.showInviteButton

        renderCircleBottomSheet(state)
        if (profile) renderProfileSheet(state)

        val bandId = state.selectedView?.bandId
        if (sheetBandId != null && bandId != sheetBandId) {
            sheetPeekPx = 0
            sheetBehavior?.state = BottomSheetBehavior.STATE_COLLAPSED
        }
        if (bandId != null) sheetBandId = bandId
    }

    /**
     * A guarded wearer's profile card: name and battery, where the band was
     * last and when, its status in the Device tab's words (never "Online"),
     * and its last check-in's time when it ever checked in. During an
     * unanswered panic ([TrackUiState.showProfilePanic], Stitch
     * home_track_watcher_alert): a red badge before the name, the battery
     * pill in red, "Panic triggered" in place of the chips, and Track
     * incident in place of the two buttons.
     */
    private fun renderProfileSheet(state: TrackUiState) {
        val context = requireContext()
        val view = state.selectedView as? TrackView.Guarding
        val panic = state.showProfilePanic
        tvProfileName.text = state.wearerName
            ?: view?.circle?.ownerShownName?.ifBlank { null }
            ?: getString(R.string.label_track_wearer_unknown)
        flProfilePanicBadge.isVisible = panic

        // Battery: the alert rows' symbol and colour, orange text when low;
        // red in a red ring during a panic.
        val battery = state.battery
        llProfileBattery.isVisible = battery != null
        if (battery != null) {
            llProfileBattery.setBackgroundResource(if (panic) R.drawable.bg_pill_panic else R.drawable.bg_pill_variant)
            ivProfileBattery.setImageResource(AlertFormatting.batteryIcon(battery))
            ivProfileBattery.imageTintList = ColorStateList.valueOf(
                context.getColor(if (panic) R.color.alert_panic else AlertFormatting.batteryColor(battery))
            )
            tvProfileBattery.text = getString(
                if (battery.isCharging) R.string.label_alert_battery_level_charging
                else R.string.label_alert_battery_level,
                battery.percent
            )
            tvProfileBattery.setTextColor(
                context.getColor(
                    when {
                        panic -> R.color.alert_panic
                        state.profileBatteryLow -> R.color.alert_low_battery
                        else -> R.color.text_primary
                    }
                )
            )
            llProfileBattery.contentDescription = getString(
                if (battery.isCharging) R.string.label_alert_battery_charging
                else R.string.label_alert_battery,
                battery.percent
            )
        }

        // Where: a name the alert screens found, "On the move", or none yet.
        tvProfilePlace.text = when (val place = state.profilePlace) {
            BandPosition.None -> getString(R.string.label_track_signal_no_location)
            else -> {
                val where = when (place) {
                    is BandPosition.Named -> place.name
                    BandPosition.Moving -> getString(R.string.label_track_profile_on_the_move)
                    else -> getString(R.string.label_device_place_unnamed)
                }
                state.locatedElapsed
                    ?.let { getString(R.string.label_track_profile_place_updated, where, elapsedText(it)) }
                    ?: getString(R.string.label_track_profile_place_updated_unknown, where)
            }
        }

        // Status: short words that fit the chip (2026-12-12), "Reporting" or
        // "Seen 2h ago", never "Online"; TalkBack gets the Device tab's full
        // wording. Green with a brand dot while reporting, grey otherwise.
        val status = state.profileStatus
        llProfileStatus.isVisible = status != ProfileStatus.Hidden
        tvProfileStatus.text = when (status) {
            ProfileStatus.Reporting -> getString(R.string.label_device_status_reporting)
            is ProfileStatus.LastSeen -> shortAgo(
                status.elapsed,
                R.string.label_track_profile_seen,
                R.string.label_track_profile_seen_now
            )
            ProfileStatus.LastSeenUnknown -> getString(R.string.label_track_profile_seen_unknown)
            ProfileStatus.Hidden -> null
        }
        llProfileStatus.contentDescription = when (status) {
            ProfileStatus.Reporting -> getString(R.string.label_device_status_reporting)
            is ProfileStatus.LastSeen ->
                getString(R.string.label_device_status_last_seen, elapsedText(status.elapsed))
            ProfileStatus.LastSeenUnknown -> getString(R.string.label_device_status_last_seen_unknown)
            ProfileStatus.Hidden -> null
        }
        val reporting = status == ProfileStatus.Reporting
        llProfileStatus.backgroundTintList = ColorStateList.valueOf(
            context.getColor(if (reporting) R.color.green_tint else R.color.offline_tint)
        )
        viewProfileStatusDot.backgroundTintList = ColorStateList.valueOf(
            context.getColor(if (reporting) R.color.brand_primary else R.color.offline)
        )
        tvProfileStatus.setTextColor(
            context.getColor(if (reporting) R.color.brand_primary_dark else R.color.text_secondary)
        )

        // Check-in: only when the band has ever checked in. "Check-in 3h ago"
        // (2026-12-12): shorter than a clock time, and right for one days old.
        val checkIn = state.lastCheckIn
        llProfileCheckIn.isVisible = checkIn != null
        if (checkIn != null) {
            val elapsed = checkIn.elapsed
            tvProfileCheckIn.text = if (elapsed == null) {
                getString(R.string.label_track_profile_checkin_unknown)
            } else {
                shortAgo(elapsed, R.string.label_track_profile_checkin, R.string.label_track_profile_checkin_now)
            }
            llProfileCheckIn.contentDescription = getString(
                R.string.cd_track_profile_checkin,
                elapsed?.let(::elapsedText) ?: AlertFormatting.formatTimestamp(checkIn.alert.timestamp)
            )
        }

        // The panic's own card and button, in place of the chips and the two.
        llProfileChips.isVisible = !panic && (status != ProfileStatus.Hidden || checkIn != null)
        cardProfilePanic.isVisible = panic
        viewProfileActionsDivider.isVisible = !panic
        btnProfileViewAlerts.isVisible = !panic
        btnProfileSeeMembers.isVisible = !panic
        btnProfileTrackIncident.isVisible = panic
        val bandPanic = state.bandPanic
        if (panic && bandPanic != null) {
            val time = AlertFormatting.clockTime(bandPanic.timestamp)
            val onIt = state.signalOnIt
            tvProfilePanicDetail.text = if (onIt == null) {
                getString(R.string.label_track_profile_panic_detail, time)
            } else {
                getString(R.string.label_track_profile_panic_detail_on_it, time, OnItText.of(context, onIt))
            }
        }

        btnProfileSeeMembers.setText(
            if (state.showProfileMembers) R.string.btn_track_profile_hide_members
            else R.string.btn_track_profile_see_members
        )
    }

    /**
     * The collapsed sheet's height, and the `Space` the map's controls stack
     * on, which follows it.
     */
    private fun applySheetPeek(peekPx: Int) {
        val behavior = sheetBehavior ?: return
        if (behavior.peekHeight != peekPx) behavior.peekHeight = peekPx
        if (spaceSheetPeek.layoutParams.height != peekPx) {
            spaceSheetPeek.layoutParams = spaceSheetPeek.layoutParams.apply { height = peekPx }
        }
    }

    /**
     * The collapsed sheet ends where its first hidden part starts, measured
     * because what the sheet holds comes and goes and grows with the font:
     * - the profile card: at the hairline over its buttons, so collapsed it
     *   shows the name, the address and the chips (Stitch
     *   home_track_watcher_collapsed); during a panic, at its foot, so the
     *   panic card and Track incident always show;
     * - the own band with a Circle: at the recent alerts' header, so
     *   collapsed it shows the members (home_track_wearer_collapsed);
     * - with no Circle: the fixed peek, the handle and the alerts' header.
     * Applied on the next frame, never inside the layout pass that measured it.
     */
    private fun measureSheetPeek() {
        val state = lastState ?: return
        val px = when {
            state.showProfileSheet && state.showProfilePanic ->
                bottomInSheet(llProfileActions)?.let { it + sheetPanelBottomPadding() }
            state.showProfileSheet -> topInSheet(viewProfileActionsDivider)
            llCirclePanel.isVisible -> topInSheet(llRecentAlertsHeader)
            else -> null
        } ?: return
        if (px <= 0 || px == sheetPeekPx) return
        sheetPeekPx = px
        sheetPanel.post { if (view != null) renderSheetPeek() }
    }

    /** Where [child] starts, in pixels from the sheet's top edge; null before it is laid out. */
    private fun topInSheet(child: View): Int? {
        if (!child.isVisible || child.height == 0) return null
        var top = 0
        var at: View = child
        while (at !== sheetPanel) {
            top += at.top
            at = at.parent as? View ?: return null
        }
        return top
    }

    private fun bottomInSheet(child: View): Int? = topInSheet(child)?.let { it + child.height }

    private fun sheetPanelBottomPadding(): Int =
        (sheetPanel.getChildAt(0) as? View)?.paddingBottom ?: 0

    /** The peek for what the sheet shows now: measured when it has been, else the fixed one. */
    private fun renderSheetPeek() {
        val state = lastState ?: return
        val hasCircle = state.membersCircleId != null
        val fixedDp = when {
            state.showProfileSheet -> PROFILE_SHEET_PEEK_DP
            hasCircle -> CIRCLE_SHEET_PEEK_DP
            else -> PERSONAL_SHEET_PEEK_DP
        }
        val measured = state.showProfileSheet || hasCircle
        applySheetPeek(
            if (measured && sheetPeekPx > 0) sheetPeekPx
            else (fixedDp * resources.displayMetrics.density).toInt()
        )
    }

    /**
     * The sheet's top: the members of the Circle behind the view (the one
     * guarded, or the one the account owns), a tap on any of them or Manage
     * opening the Circle's screen. Hidden when there is no such Circle.
     */
    private fun renderCircleBottomSheet(state: TrackUiState) {
        val hasCircle = state.membersCircleId != null
        if (llCirclePanel.isVisible != hasCircle) {
            // What is measured changes: measure afresh.
            sheetPeekPx = 0
            llCirclePanel.isVisible = hasCircle
        }
        renderSheetPeek()
        if (!hasCircle) return

        val members = state.circleMembers.map { memberUi(it, state) }
        tvCircleMembersTitle.text = getString(R.string.label_circle_members_header, members.size)
        circleAvatarAdapter.submitMembers(members, selectedUid = null)
        val error = state.circleMembersError
        tvCircleMembersError.isVisible = error != null
        if (error != null) tvCircleMembersError.text = error
    }

    /**
     * A member as the avatar strip draws it. Only the wearer has a status,
     * and it is the band on screen: guardians wear nothing Track reads.
     */
    private fun memberUi(member: CircleMember, state: TrackUiState): CircleMemberUi {
        val isWearer = member.role == CircleRole.WEARER
        return CircleMemberUi(
            uid = member.uid,
            displayName = member.shownName,
            photoUrl = member.photoUrl,
            role = member.role,
            deviceId = member.deviceId,
            isCurrentUser = member.isCurrentUser,
            face = BandMarkerFace.ofMember(name = member.displayName, photoUrl = member.photoUrl),
            isPrimary = member.isPrimary,
            hasReported = isWearer && state.hasReported,
            isOnline = isWearer && state.isOnline,
            latestAlert = if (isWearer && state.panicActive) state.bandPanic else null
        )
    }

    /**
     * Brings the pins into line with [pins] when the list changes, and only
     * then: a walking band moves the face every few seconds without touching
     * them.
     *
     * **One alert arriving changes one pin** (2026-11-24). Every pin used to
     * be detached and rebuilt whenever anything about the list changed, so a
     * single new alert re-created all ten markers and every one of them
     * flickered. Now a pin is matched to its marker by `sequenceId`: a pin
     * that is gone has its own marker removed, a pin that stayed keeps its
     * marker (moved only if its spot moved), and a pin that is new gets one
     * marker of its own.
     *
     * The marker carries its pin as its related object rather than capturing
     * it in the tap listener, so a reused marker can never report the pin it
     * was created with.
     *
     * The order of the folder's items is the drawing order, so it is kept
     * oldest-first: where two pins overlap on screen the newest is on top, and
     * it takes the tap. [reorderPins] only ever moves references.
     *
     * An open label follows its own pin: it stays open while the pin is still
     * there and has not moved, is reopened by [renderPinLabel] when it has,
     * and closes with the pin when it goes.
     */
    private fun renderPins(pins: List<AlertPin>) {
        if (pins == appliedPins) return
        val folder = pinFolder ?: return

        val wanted = pins.associateBy { it.alert.sequenceId }
        val labelled = appliedPinLabel?.pin?.alert?.sequenceId
        var labelPinChanged = false

        // Gone: each dropped pin's own marker, not the whole folder.
        val existing = pinMarkers.iterator()
        while (existing.hasNext()) {
            val (sequenceId, pinMarker) = existing.next()
            if (sequenceId in wanted) continue
            if (sequenceId == labelled) labelPinChanged = true
            folder.remove(pinMarker)
            pinMarker.onDetach(mapView)
            existing.remove()
        }

        // Still there: the same marker. New: one marker. Oldest first, so a
        // marker added now lands on top of the ones already there.
        for (pin in pins.asReversed()) {
            val point = GeoPoint(pin.lat, pin.lng)
            val reused = pinMarkers[pin.alert.sequenceId]
            if (reused != null) {
                reused.relatedObject = pin
                if (reused.position != point) {
                    reused.position = point
                    if (pin.alert.sequenceId == labelled) labelPinChanged = true
                }
                continue
            }
            val icon = pinIcon(pin.type) ?: continue
            val pinMarker = Marker(mapView).apply {
                position = point
                relatedObject = pin
                this.icon = ContextCompat.getDrawable(requireContext(), icon)
                setAnchor(PIN_ANCHOR_U, PIN_ANCHOR_V)
                // The label sits just above the pin's head, not over it.
                setInfoWindow(pinLabelWindow)
                setInfoWindowAnchor(PIN_ANCHOR_U, 0f)
                // osmdroid's default tap pans to the marker; a pin only opens its label.
                setPanToView(false)
                setOnMarkerClickListener { tapped, _ ->
                    (tapped.relatedObject as? AlertPin)?.let { viewModel.onAlertPinTapped(it.alert) }
                    true
                }
            }
            folder.add(pinMarker)
            pinMarkers[pin.alert.sequenceId] = pinMarker
        }

        // An open label whose pin has moved or gone would sit where the pin
        // used to be: dropped here, so renderPinLabel opens it afresh.
        if (labelPinChanged) {
            pinLabelWindow?.close()
            appliedPinLabel = null
        }

        reorderPins(pins, folder)
        appliedPins = pins
        mapView.invalidate()
    }

    /**
     * Puts the folder's items back in drawing order, oldest first, if adding
     * or removing a pin has disturbed it. [FolderOverlay.getItems] is
     * documented as the folder's own list, and only this Fragment's pin
     * markers are ever in it, so reordering it moves references and detaches,
     * re-creates and redraws nothing.
     */
    private fun reorderPins(pins: List<AlertPin>, folder: FolderOverlay) {
        val order = pins.asReversed().mapNotNull { pinMarkers[it.alert.sequenceId] }
        val items = folder.items
        if (items.size != order.size) return
        if (order.indices.none { items[it] !== order[it] }) return
        items.clear()
        items.addAll(order)
    }

    /**
     * Opens, moves, re-words or closes the one label, as the state says. The
     * band's own "Your band" bubble is closed when a pin's opens, so only
     * one label is ever over the map.
     */
    private fun renderPinLabel(label: AlertPinLabel?) {
        if (label == appliedPinLabel) return
        appliedPinLabel = label

        val pinMarker = label?.let { pinMarkers[it.pin.alert.sequenceId] }
        if (label == null || pinMarker == null) {
            pinLabelWindow?.close()
            return
        }
        marker?.closeInfoWindow()
        pinMarker.title = pinLabelText(label)
        pinMarker.showInfoWindow()
    }

    /** "Panic, 5 min ago": the alert rows' own type name and time wording. */
    private fun pinLabelText(label: AlertPinLabel): String = getString(
        R.string.label_track_alert_pin,
        getString(AlertFormatting.typeLabel(label.pin.type)),
        AlertFormatting.relativeTime(requireContext(), AlertRow(label.pin.alert, elapsed = label.elapsed))
    )

    /** Each pinned type's pin: its colour and its symbol. Never null for a type the selector pins. */
    @DrawableRes
    private fun pinIcon(type: AlertType): Int? = when (type) {
        AlertType.PANIC -> R.drawable.ic_alert_pin_panic
        AlertType.CHECKIN -> R.drawable.ic_alert_pin_checkin
        AlertType.LOW_BATTERY -> R.drawable.ic_alert_pin_low_battery
        AlertType.TRACKING_UPDATE -> null
    }

    /**
     * The signal stub (2026-12-07), in place of the status card and the
     * check-in pill: the band's latest check-in or alert, in its type's colour
     * and symbol, with how long ago it was. A tap puts it on the map
     * ([TrackViewModel.onSignalClicked]); with no band, it opens the join step.
     */
    private fun renderSignal(state: TrackUiState) {
        val context = context ?: return
        val signal = state.signal
        val onIt = state.signalOnIt
        val (header, colorRes, iconRes) = when (signal) {
            is TrackSignal.Latest -> {
                val type = signal.type
                Triple(
                    when (type) {
                        AlertType.CHECKIN -> getString(R.string.label_track_signal_checkin)
                        // The panic's answer in the words, its colour in the
                        // pill (2026-12-11); always with the panic icon, so
                        // the stub never hides that the band sent a panic.
                        AlertType.PANIC -> when (state.signalPanicAnswer) {
                            PanicAnswer.ACKNOWLEDGED -> acknowledgedText(onIt)
                            PanicAnswer.RESOLVED -> getString(R.string.label_track_signal_resolved)
                            else -> getString(R.string.label_track_signal_panic)
                        }
                        // "Battery 15%", or "Low battery" with no reading.
                        AlertType.LOW_BATTERY -> state.signalBatteryPercent
                            ?.let { getString(R.string.label_track_signal_battery, it) }
                            ?: getString(AlertFormatting.typeLabel(type))
                        else -> getString(R.string.label_track_signal_alert)
                    },
                    when (state.signalPanicAnswer) {
                        // The Acknowledged and Resolved chips' colours (rows, Incident view).
                        PanicAnswer.ACKNOWLEDGED -> R.color.alert_low_battery
                        PanicAnswer.RESOLVED -> R.color.brand_primary
                        else -> AlertFormatting.typeColor(type)
                    },
                    if (type == AlertType.CHECKIN) R.drawable.ic_check_circle else AlertFormatting.typeIcon(type)
                )
            }
            TrackSignal.NoBand -> Triple(getString(R.string.label_track_signal_join), R.color.text_secondary, R.drawable.ic_info)
            TrackSignal.Loading -> Triple(getString(R.string.label_track_signal_loading), R.color.text_hint, R.drawable.ic_history)
            TrackSignal.None -> Triple(getString(R.string.label_track_signal_none), R.color.text_secondary, R.drawable.ic_info)
            TrackSignal.Unavailable -> Triple(getString(R.string.label_track_signal_unavailable), R.color.rule_unmet, R.drawable.ic_warning)
        }
        // One line (2026-12-12): "Check-in · 5m". Only a message from the band
        // has a time, and only when its timestamp could be read.
        tvCheckInLabel?.text = header
        val elapsed = (signal as? TrackSignal.Latest)?.elapsed
        tvCheckIn.isVisible = elapsed != null
        if (elapsed != null) tvCheckIn.text = getString(R.string.label_track_signal_time, shortElapsedText(elapsed))

        // Solid red, its words and symbol in the surface colour, during an
        // unanswered panic; otherwise the symbol on a pale circle of its colour.
        val chrome = state.panicChrome
        val color = context.getColor(colorRes)
        val onPanic = context.getColor(R.color.on_panic)
        ivCheckInStatus?.let { iv ->
            iv.setImageResource(iconRes)
            iv.imageTintList = ColorStateList.valueOf(if (chrome) onPanic else color)
        }
        flCheckInIndicator?.backgroundTintList = ColorStateList.valueOf(
            if (chrome) android.graphics.Color.TRANSPARENT else ColorUtils.setAlphaComponent(color, 0x29)
        )
        val textColor = context.getColor(if (chrome) R.color.on_panic else R.color.text_primary)
        tvCheckInLabel?.setTextColor(textColor)
        tvCheckIn.setTextColor(textColor)
        cardCheckIn?.setCardBackgroundColor(
            context.getColor(if (chrome) R.color.alert_panic else R.color.surface_elevated)
        )
        cardCheckIn?.strokeWidth = if (chrome) 0 else (resources.displayMetrics.density).toInt().coerceAtLeast(1)

        val tappable = signal is TrackSignal.Latest || signal == TrackSignal.NoBand
        cardCheckIn?.isClickable = tappable
        // TalkBack gets the time in words: "5m" would be read as five metres.
        cardCheckIn?.contentDescription =
            if (elapsed == null) header else getString(R.string.cd_track_signal, header, elapsedText(elapsed))
    }

    /**
     * An acknowledged panic on the stub: "Acknowledged by Ana", "Acknowledged
     * by Ana +2", or plain "Acknowledged" with no name to give.
     */
    private fun acknowledgedText(onIt: OnIt?): String {
        val name = onIt?.firstName ?: return getString(R.string.label_track_signal_acknowledged)
        return if (onIt.others == 0) {
            getString(R.string.label_track_signal_acknowledged_by, name)
        } else {
            getString(R.string.label_track_signal_acknowledged_by_more, name, onIt.others)
        }
    }

    /**
     * A chip's short age (2026-12-12): [agoRes] around "5m", "2h" or "3d"
     * ("Seen 2h ago"), or [nowRes] under a minute ("Seen just now").
     */
    private fun shortAgo(elapsed: Elapsed, agoRes: Int, nowRes: Int): String =
        if (elapsed is Elapsed.Seconds) getString(nowRes) else getString(agoRes, shortElapsedText(elapsed))

    /** The stub's short time: "now", "5m", "2h", "3d" (2026-12-12). */
    private fun shortElapsedText(elapsed: Elapsed): String = when (elapsed) {
        is Elapsed.Seconds -> getString(R.string.label_track_time_now)
        is Elapsed.Minutes -> getString(R.string.label_track_time_minutes, elapsed.value.toInt())
        is Elapsed.Hours -> getString(R.string.label_track_time_hours, elapsed.value.toInt())
        is Elapsed.Days -> getString(R.string.label_track_time_days, elapsed.value.toInt())
    }

    /**
     * Shows the signal stub, or fades it away once its time is up
     * ([SignalStubTimer]): a message from the band and "Nothing recent" for
     * 12 s, since the sheet says the same; loading, a failed read and "Join
     * Circle" for as long as they last. Hidden means invisible, not gone, so
     * the re-centre button stacked on it never moves; an invisible view
     * takes no taps.
     */
    private fun renderStubVisibility() {
        val card = cardCheckIn ?: return
        val state = lastState ?: return
        val key = SignalStubTimer.keyOf(state.signal, state.selectedView?.bandId, state.signalPanicAnswer)
        card.removeCallbacks(stubTimeUp)
        when (val decision = stubTimer.decide(key, SystemClock.elapsedRealtime())) {
            is SignalStubTimer.Decision.Show -> {
                if (card.visibility != View.VISIBLE || card.alpha < 1f) {
                    card.animate().cancel()
                    card.visibility = View.VISIBLE
                    card.animate().alpha(1f).setDuration(STUB_FADE_IN_MS).start()
                }
                decision.hideInMs?.let { card.postDelayed(stubTimeUp, it) }
            }
            SignalStubTimer.Decision.Hide -> {
                if (card.visibility == View.VISIBLE) {
                    card.animate().cancel()
                    card.animate().alpha(0f).setDuration(STUB_FADE_OUT_MS)
                        .withEndAction { card.visibility = View.INVISIBLE }
                        .start()
                }
            }
        }
    }

    /** "just now", "5 min ago", "2 hr ago", "3 days ago": the alert rows' wording. */
    private fun elapsedText(elapsed: Elapsed): String = when (elapsed) {
        is Elapsed.Seconds -> getString(R.string.label_alert_just_now)
        is Elapsed.Minutes -> quantity(R.plurals.label_alert_minutes_ago, elapsed.value)
        is Elapsed.Hours -> quantity(R.plurals.label_alert_hours_ago, elapsed.value)
        is Elapsed.Days -> quantity(R.plurals.label_device_days_ago, elapsed.value)
    }

    private fun quantity(resId: Int, value: Long): String =
        resources.getQuantityString(resId, value.toInt(), value.toInt())

    /**
     * Three different reasons there is no marker, which all look like an empty
     * map but mean different things to someone checking on a person: the read
     * failed, the band has never reported, or it is reporting without a fix.
     */
    private fun renderEmptyView(state: TrackUiState) {
        val message = when {
            // A build without a MapTiler key: no tiles will ever load.
            !MapTilerTileSource.hasApiKey -> getString(R.string.label_track_map_unavailable)
            // Nothing to show at all: the signal stub says so and offers Join.
            state.wearerStatus == WearerStatus.NO_BAND -> null
            state.isLoading -> null
            state.errorMessage != null -> state.errorMessage
            // The band has never sent coordinates, so there is no face: said
            // here since the signal stub lost its second line (2026-12-12).
            state.noLocationYet -> getString(R.string.label_track_signal_no_location)
            // No panic, no tracking session, nothing tapped: the empty map
            // needs no label (its "No active alert" was removed 2026-12-11).
            !state.bandOnMap -> null
            // The face is on the map (the band's last known position, or a tapped signal).
            state.mapLocation != null -> null
            !state.hasReported -> getString(R.string.label_track_never_reported)
            !state.hasFix -> getString(R.string.label_track_no_fix)
            else -> null
        }

        tvEmpty.visibility = if (message == null) View.GONE else View.VISIBLE
        if (message != null) tvEmpty.text = message
    }

    // ── Circle & Wearer switcher (Life360 style) ──────────────────────────────

    /** The top-bar pill: "My band", or the first name of the wearer being viewed. */
    private fun renderWearerSwitcher(state: TrackUiState) {
        tvWearerName.text = when (val view = state.selectedView) {
            is TrackView.Guarding -> wearerLabel(state, view)
            else -> getString(R.string.label_track_my_band)
        }
    }

    /**
     * A guarded wearer's first name, with a last initial when two share it
     * (a Circle has no name since 2026-12-10); "Wearer" without a stored name.
     */
    private fun wearerLabel(state: TrackUiState, view: TrackView.Guarding): String =
        state.wearerLabels[view.key].orEmpty().ifEmpty { getString(R.string.label_track_wearer_unknown) }

    /**
     * The panic look (Stitch home_track_watcher_alert, 2026-12-12), applied
     * only when it changes: the top fade, the pill's dot and ring, the bell
     * (ringing, in red), the layers and re-centre buttons, and the sheet's
     * edge and handle, all red while [TrackUiState.panicChrome]. The signal
     * stub follows it in [renderSignal]; the face is red by its own ring.
     */
    private fun renderPanicChrome(panic: Boolean) {
        if (panic == appliedPanicChrome) return
        appliedPanicChrome = panic
        val context = requireContext()
        val density = resources.displayMetrics.density
        topScrim.setBackgroundResource(
            if (panic) R.drawable.bg_track_top_scrim_panic else R.drawable.bg_track_top_scrim
        )

        switcherDot.backgroundTintList =
            ColorStateList.valueOf(context.getColor(if (panic) R.color.alert_panic else R.color.brand_primary))
        cardWearerSwitcher.setStrokeColor(
            ColorStateList.valueOf(context.getColor(if (panic) R.color.alert_panic else R.color.map_control_stroke))
        )
        cardWearerSwitcher.strokeWidth = ((if (panic) 2f else 1f) * density).toInt()

        btnNotifications.setIconResource(if (panic) R.drawable.ic_notifications_active else R.drawable.ic_notifications)
        btnNotifications.iconTint =
            ColorStateList.valueOf(context.getColor(if (panic) R.color.alert_panic else R.color.text_primary))
        btnNotifications.strokeColor =
            ColorStateList.valueOf(context.getColor(if (panic) R.color.panic_stroke_soft else R.color.map_control_stroke))

        for (control in listOf(btnLayers, btnNavigate)) {
            control.strokeColor = ColorStateList.valueOf(
                context.getColor(if (panic) R.color.panic_stroke_soft else R.color.map_control_stroke)
            )
            control.iconTint = if (panic) {
                ContextCompat.getColorStateList(context, R.color.map_control_icon_panic)
            } else {
                ContextCompat.getColorStateList(context, R.color.map_control_icon)
            }
        }

        sheetPanel.setStrokeColor(
            ColorStateList.valueOf(context.getColor(if (panic) R.color.alert_panic else R.color.outline))
        )
        sheetPanel.strokeWidth = ((if (panic) 2f else 1f) * density).toInt()
        sheetHandle.imageTintList =
            ColorStateList.valueOf(context.getColor(if (panic) R.color.panic_stroke_faint else R.color.outline))
    }

    /**
     * Opens the switcher (Stitch home_track_circle_selector): a sheet from
     * the top over a dim, one row per view (the own band, then each wearer
     * guarded), then Join circle and, when the view has a Circle, Manage
     * circle. A tap on a row shows that band and closes it.
     */
    private fun showSwitcher(state: TrackUiState) {
        releaseSwitcherAvatars()
        switcherItems.removeAllViews()
        tvSwitcherName.text = tvWearerName.text

        for (view in state.views) {
            val row = layoutInflater.inflate(R.layout.item_circle_switcher_row, switcherItems, false)
            val card = row.findViewById<MaterialCardView>(R.id.card_circle_switcher_row)
            val tvTitle = row.findViewById<TextView>(R.id.tv_switcher_row_title)
            val tvSubtitle = row.findViewById<TextView>(R.id.tv_switcher_row_subtitle)
            val ring = row.findViewById<View>(R.id.view_switcher_row_ring)
            val radio = row.findViewById<View>(R.id.view_switcher_row_radio)
            val avatar = AvatarImage(
                row.findViewById(R.id.iv_switcher_row_avatar),
                row.findViewById(R.id.tv_switcher_row_initials)
            )
            switcherAvatars += avatar

            val isActive = state.selectedView?.key == view.key
            val face = switcherFace(state, view, isActive)
            avatar.show(face.photoUrl, face.initials)

            when (view) {
                is TrackView.Own -> {
                    tvTitle.setText(R.string.label_circle_personal_mode)
                    val count = state.ownedCircles.firstOrNull()?.memberCount ?: 0
                    tvSubtitle.text = if (count > 0) {
                        resources.getQuantityString(R.plurals.label_switcher_wearer_members, count, count)
                    } else {
                        getString(R.string.label_switcher_wearer)
                    }
                }
                is TrackView.Guarding -> {
                    tvTitle.text = getString(R.string.title_circle_of, wearerLabel(state, view))
                    val count = view.circle.memberCount
                    tvSubtitle.text =
                        resources.getQuantityString(R.plurals.label_switcher_guardian_members, count, count)
                }
            }
            styleSwitcherRow(card, tvSubtitle, ring, radio, isActive)
            card.contentDescription = getString(R.string.cd_track_switcher_row, tvTitle.text, tvSubtitle.text)
            card.isSelected = isActive
            card.setOnClickListener {
                closeSwitcher()
                viewModel.onViewSelected(view.key)
            }
            switcherItems.addView(row)
        }

        // Manage: the own band's Circle, or the guarded band's.
        btnSwitcherManage.isVisible = when (state.selectedView) {
            is TrackView.Own -> state.ownedCircles.isNotEmpty() || state.membersCircleId != null
            else -> state.membersCircleId != null
        }

        switcherOverlay.isVisible = true
        animateSwitcherIn()
        switcherBack.isEnabled = true
        // The host dims the bottom bar too (the overlay cannot reach it).
        homeViewModel.onTrackSwitcherOpened()
    }

    /**
     * The sheet drops [SwitcherMotion.DROP_DP] into place as it fades in, and
     * the dim fades in under it. Also stops a close still on its way.
     */
    private fun animateSwitcherIn() {
        switcherScrim.animate().cancel()
        switcherCard.animate().cancel()
        switcherClosing = false
        switcherScrim.alpha = 0f
        switcherCard.alpha = 0f
        switcherCard.translationY = -SwitcherMotion.DROP_DP * resources.displayMetrics.density
        val ease = LinearOutSlowInInterpolator()
        switcherScrim.animate().alpha(1f)
            .setDuration(SwitcherMotion.OPEN_MS).setInterpolator(ease).start()
        switcherCard.animate().alpha(1f).translationY(0f)
            .setDuration(SwitcherMotion.OPEN_MS).setInterpolator(ease).start()
    }

    /** The chosen row green in a brand ring with a filled radio; the others grey. */
    private fun styleSwitcherRow(
        card: MaterialCardView,
        subtitle: TextView,
        ring: View,
        radio: View,
        active: Boolean
    ) {
        val context = requireContext()
        val density = resources.displayMetrics.density
        card.setCardBackgroundColor(context.getColor(if (active) R.color.switcher_row_active else R.color.switcher_row))
        card.strokeColor = context.getColor(if (active) R.color.map_control_stroke else R.color.outline)
        subtitle.setTextColor(context.getColor(if (active) R.color.brand_primary_dark else R.color.text_secondary))
        (ring.background.mutate() as? android.graphics.drawable.GradientDrawable)?.setStroke(
            ((if (active) 2f else 1f) * density).toInt().coerceAtLeast(1),
            context.getColor(if (active) R.color.brand_primary else R.color.outline)
        )
        radio.setBackgroundResource(if (active) R.drawable.bg_switcher_radio_checked else R.drawable.bg_switcher_radio)
    }

    /**
     * A row's face: the session's for the own band; the wearer's photo for
     * the band on screen (its members are read), else the wearer's initials
     * (a Circle stores only the owner's name).
     */
    private fun switcherFace(state: TrackUiState, view: TrackView, active: Boolean): BandMarkerFace = when {
        active -> state.markerFace
        view is TrackView.Own -> state.ownFace
        view is TrackView.Guarding -> BandMarkerFace.ofMember(name = view.circle.ownerName, photoUrl = null)
        else -> state.markerFace
    }

    /**
     * Closes the switcher: back up and faded out, or at once when [animate]
     * is false (Track is being hidden, so nobody would see it). The host's
     * dim is told first, so it fades out alongside. A close already on its
     * way is left to finish, unless this one is immediate.
     */
    private fun closeSwitcher(animate: Boolean = true) {
        if (view == null) return
        switcherBack.isEnabled = false
        if (!switcherOverlay.isVisible) return
        if (switcherClosing) {
            if (!animate) finishCloseSwitcher()
            return
        }
        switcherClosing = true
        homeViewModel.onTrackSwitcherClosed()
        if (!animate) {
            finishCloseSwitcher()
            return
        }
        val ease = FastOutLinearInInterpolator()
        switcherScrim.animate().alpha(0f)
            .setDuration(SwitcherMotion.CLOSE_MS).setInterpolator(ease).start()
        switcherCard.animate().alpha(0f)
            .translationY(-SwitcherMotion.DROP_DP * resources.displayMetrics.density)
            .setDuration(SwitcherMotion.CLOSE_MS).setInterpolator(ease)
            .withEndAction { finishCloseSwitcher() }
            .start()
    }

    /** The switcher gone, its views back at rest for the next open. */
    private fun finishCloseSwitcher() {
        switcherScrim.animate().cancel()
        switcherCard.animate().cancel()
        switcherOverlay.isVisible = false
        switcherScrim.alpha = 1f
        switcherCard.alpha = 1f
        switcherCard.translationY = 0f
        switcherClosing = false
        releaseSwitcherAvatars()
    }

    private fun releaseSwitcherAvatars() {
        switcherAvatars.forEach { it.dispose() }
        switcherAvatars.clear()
    }

    // ── Events ────────────────────────────────────────────────────────────────

    private fun handleEvent(event: TrackEvent) {
        when (event) {
            is TrackEvent.ShowMessage ->
                Toast.makeText(requireContext(), event.text, Toast.LENGTH_SHORT).show()
            // A panic pin, or "View incident" on the band's bubble.
            is TrackEvent.OpenIncident -> homeViewModel.onOpenIncident(event.panic)
            is TrackEvent.ShowBandOnMap -> {
                pendingBandFocus = true
                applyBandFocus()
            }
            is TrackEvent.OpenJoinCircle ->
                startActivity(OnboardingActivity.intent(requireContext(), OnboardingMode.JOIN))
            // The invite plus: the existing invite card, on Safety's Circles.
            is TrackEvent.OpenInvite -> homeViewModel.onSafetySectionRequested(SafetySection.CIRCLES)
            // Manage Circle is the Safety tab since 2026-12-10: Circles for
            // the account's own, Watching for one it guards (2026-12-11).
            is TrackEvent.OpenCircleOnSafety -> homeViewModel.onSafetySectionRequested(
                SafetySection.forCircle(
                    event.circleId,
                    lastState?.ownedCircles.orEmpty().map { it.id }
                )
            )
        }
    }

    private fun handleAlertEvent(event: AlertEvent) {
        when (event) {
            is AlertEvent.ShowMessage ->
                Toast.makeText(requireContext(), event.text, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val TAG = "TrackFragment"

        /** D5: Cebu City, the default view before the band has ever reported. */
        const val DEFAULT_LAT = 10.3157
        const val DEFAULT_LNG = 123.8854
        const val DEFAULT_ZOOM = 13.0

        /**
         * Street level: used once when the first fix arrives, and as the
         * zoom a re-centre comes back to when the user had zoomed out past it.
         */
        const val FIX_ZOOM = 16.0

        /** The "Last seen" label's text size; above the 10 sp floor the credits keep. */
        const val STALE_LABEL_TEXT_SP = 12f

        /** The signal stub's fades ([renderStubVisibility]). DESIGN: Jul */
        const val STUB_FADE_IN_MS = 200L
        const val STUB_FADE_OUT_MS = 400L

        /** How long the re-centre's pan and zoom take. */
        const val RECENTER_ANIMATION_MS = 600L

        /**
         * Bottom sheet peek height without and with the Circle's members;
         * the second stands in until the sheet is measured ([measureSheetPeek]).
         */
        const val PERSONAL_SHEET_PEEK_DP = 96f
        const val CIRCLE_SHEET_PEEK_DP = 172f

        /**
         * The profile card's peek (2026-12-11) before the card is first laid
         * out; after that it is measured to end above the buttons
         * ([measureSheetPeek]).
         */
        const val PROFILE_SHEET_PEEK_DP = 140f

        /**
         * An alert pin's anchor, its tip: centred, and (12, 30) of the
         * drawables' 24 x 32 viewport (`ic_alert_pin_*.xml`), so the tip is
         * on the alert's coordinates.
         */
        const val PIN_ANCHOR_U = 0.5f
        const val PIN_ANCHOR_V = 30f / 32f

        /**
         * The camera, kept across a view recreation only (see
         * [onSaveInstanceState]). Never written to disk.
         */
        const val STATE_CAMERA_LAT = "track_camera_lat"
        const val STATE_CAMERA_LNG = "track_camera_lng"
        const val STATE_CAMERA_ZOOM = "track_camera_zoom"
        const val STATE_FOLLOW_BAND = "track_follow_band"
        const val STATE_ZOOMED_TO_FIX = "track_zoomed_to_fix"
    }
}
