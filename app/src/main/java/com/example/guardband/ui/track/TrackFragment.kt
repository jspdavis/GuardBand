package com.example.guardband.ui.track

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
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
import com.example.guardband.ui.alert.OnItText
import com.example.guardband.ui.contacts.ContactsViewModel
import com.example.guardband.ui.contacts.SafetySection
import com.example.guardband.ui.device.BandPosition
import com.example.guardband.ui.home.HomeViewModel
import com.example.guardband.ui.notifications.AlertReminder
import com.example.guardband.ui.onboarding.OnboardingActivity
import com.example.guardband.ui.onboarding.OnboardingMode
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.card.MaterialCardView
import com.google.android.material.floatingactionbutton.FloatingActionButton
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
 * `track_root`, `track_map_view`, the contact prompt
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
 * `ll_track_sheet_profile`: `tv_track_profile_name`,
 * `ll_track_profile_battery` (`iv_track_profile_battery`,
 * `tv_track_profile_battery`), `tv_track_profile_place`,
 * `tv_track_profile_status`, `tv_track_profile_checkin`,
 * `ll_track_profile_actions` (`btn_track_profile_view_alerts`,
 * `btn_track_profile_see_members`)), plus the top bar's `ib_track_settings`
 * (top-left) and `ib_track_notifications` (top-right), placed as on the
 * Contacts and Device tabs.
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
    private lateinit var btnNavigate: FloatingActionButton
    private lateinit var tvCheckIn: TextView
    private lateinit var cardWearerSwitcher: MaterialCardView
    private lateinit var tvWearerName: TextView
    private var lastState: TrackUiState? = null
    private var cardCheckIn: View? = null
    private var ivCheckInStatus: ImageView? = null
    private var flCheckInIndicator: View? = null
    private var tvCheckInLabel: TextView? = null
    private var llSignalExtra: View? = null
    private var ivSignalNoLocation: ImageView? = null
    private var tvSignalExtra: TextView? = null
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
    private lateinit var btnLayers: FloatingActionButton

    // The sheet's Circle panel: the members of the Circle behind the view
    private lateinit var spaceSheetPeek: View
    private lateinit var sheetPanel: View
    private var sheetBehavior: BottomSheetBehavior<View>? = null
    private lateinit var llCirclePanel: View
    private lateinit var tvCircleMembersTitle: TextView
    private lateinit var tvCircleMembersError: TextView
    private lateinit var circleAvatarAdapter: CircleAvatarStripAdapter

    // The sheet per view (2026-12-11): the own band's content, or a guarded
    // wearer's profile card, and the invite plus over the map.
    private lateinit var btnInvite: FloatingActionButton
    private lateinit var llSheetCircle: View
    private lateinit var llSheetProfile: View
    private lateinit var llRecentAlertsHeader: View
    private lateinit var llRecentAlertsBody: View
    private lateinit var tvProfileName: TextView
    private lateinit var llProfileBattery: View
    private lateinit var ivProfileBattery: ImageView
    private lateinit var tvProfileBattery: TextView
    private lateinit var tvProfilePlace: TextView
    private lateinit var tvProfileStatus: TextView
    private lateinit var tvProfileCheckIn: TextView
    private lateinit var btnProfileSeeMembers: Button
    private lateinit var llProfileActions: View

    /**
     * The profile card's peek in pixels, measured from where its buttons
     * start ([measureProfilePeek]); 0 until the card has been laid out,
     * when [PROFILE_SHEET_PEEK_DP] stands in.
     */
    private var profilePeekPx = 0

    /**
     * The band the sheet was last rendered for, so it collapses to its peek
     * only when the band changes (a switch), never on any other update.
     * Null before the first band: the first one shown does not collapse a
     * sheet a restore brought back expanded.
     */
    private var sheetBandId: String? = null
    private var switcherPopup: PopupWindow? = null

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

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        mapView            = view.findViewById(R.id.track_map_view)
        tvEmpty             = view.findViewById(R.id.track_empty_view)
        cardWearerSwitcher  = view.findViewById(R.id.track_wearer_switcher)
        tvWearerName        = view.findViewById(R.id.tv_wearer_name)
        btnNavigate         = view.findViewById(R.id.track_navigate_button)

        cardWearerSwitcher.setOnClickListener {
            lastState?.let { showSwitcherDropdown(it) }
        }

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

        cardCheckIn        = view.findViewById(R.id.card_track_checkin)
        cardCheckIn?.setOnClickListener { viewModel.onSignalClicked() }
        tvCheckIn          = view.findViewById(R.id.track_checkin_pill)
        ivCheckInStatus    = view.findViewById(R.id.iv_track_checkin_status)
        flCheckInIndicator = view.findViewById(R.id.fl_track_checkin_indicator)
        tvCheckInLabel     = view.findViewById(R.id.tv_track_checkin_label)
        llSignalExtra      = view.findViewById(R.id.ll_track_signal_extra)
        ivSignalNoLocation = view.findViewById(R.id.iv_track_signal_no_location)
        tvSignalExtra      = view.findViewById(R.id.tv_track_signal_extra)

        spaceSheetPeek = view.findViewById(R.id.space_track_sheet_peek)
        sheetPanel = view.findViewById(R.id.track_recent_alerts_panel)
        sheetBehavior = runCatching { BottomSheetBehavior.from(sheetPanel) }.getOrNull()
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
        tvProfileStatus = sheetPanel.findViewById(R.id.tv_track_profile_status)
        tvProfileCheckIn = sheetPanel.findViewById(R.id.tv_track_profile_checkin)
        btnProfileSeeMembers = sheetPanel.findViewById(R.id.btn_track_profile_see_members)
        llProfileActions = sheetPanel.findViewById(R.id.ll_track_profile_actions)
        // The card's height changes with its chips (none for a band that has
        // sent nothing yet), so its peek is measured after every layout.
        llSheetProfile.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            measureProfilePeek()
        }
        // View alerts: Alert history, which already follows the band Track shows.
        sheetPanel.findViewById<Button>(R.id.btn_track_profile_view_alerts)
            .setOnClickListener { homeViewModel.onSeeAllAlertsClicked() }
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
        attribution = MapAttribution(
            view.findViewById(R.id.track_map_attribution),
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

        view.findViewById<ImageButton>(R.id.ib_track_notifications)
            .setOnClickListener { homeViewModel.onNotificationsClicked() }
        view.findViewById<ImageButton>(R.id.ib_track_settings)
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
        // Leaving Track takes a tapped signal off the map (TrackViewModel.onTrackHidden).
        if (hidden) viewModel.onTrackHidden()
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
        // Detaches every overlay too: the face, the pin folder and each pin.
        switcherPopup?.dismiss()
        switcherPopup = null
        profilePeekPx = 0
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
        val bandMarker = marker ?: Marker(mapView).also {
            bandIcon?.let { icon -> it.icon = icon }
            it.setAnchor(markerIcon.anchorU, markerIcon.anchorV)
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
     * A stale face is faded as well as grey and dashed ([PinStyle.STALE]);
     * an unanswered panic, and an acknowledged one, never are. Set only on a
     * change.
     */
    private fun applyPinFade(style: PinStyle) {
        val face = marker ?: return
        val alpha = if (style == PinStyle.STALE) STALE_PIN_ALPHA else 1f
        if (face.alpha == alpha) return
        face.alpha = alpha
        mapView.invalidate()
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
            it.textLabelFontSize = (STALE_LABEL_TEXT_SP * resources.displayMetrics.scaledDensity).toInt()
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
        renderWearerSwitcher(state)
        renderContactPrompt()
        renderMapActive(state.bandOnMap)
        // D7: a layer change swaps the tile source. Done before markers so they
        // redraw on the new base map; applied only on change so a position-only
        // update never reloads the tiles.
        if (state.selectedLayer != appliedLayer) applyLayer(state.selectedLayer)
        renderEmptyView(state)
        renderSignal(state)
        btnNavigate.isEnabled = state.navigateEnabled

        // Before showFix, so a marker created now gets the face. Draws nothing
        // when the face and its ring are the same as last time: red for an
        // unanswered panic, grey and dashed once stale (TrackUiState.pinStyle).
        markerIcon.bind(state.markerFace, BandMarkerIcon.RingStyle.of(state.pinStyle))
        // The band's last known position, however old (2026-12-11, notice
        // 1.7), or a tapped signal's place; nothing only when the band has
        // never sent coordinates (TrackUiState.mapLocation).
        val location = state.mapLocation
        if (location != null) showFix(location) else removeMarker()
        applyPinFade(state.pinStyle)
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
            sheetBehavior?.state = BottomSheetBehavior.STATE_COLLAPSED
        }
        if (bandId != null) sheetBandId = bandId
    }

    /**
     * A guarded wearer's profile card: name and battery, where the band was
     * last and when, its status in the Device tab's words (never "Online"),
     * and its last check-in's time when it ever checked in.
     */
    private fun renderProfileSheet(state: TrackUiState) {
        val context = requireContext()
        val view = state.selectedView as? TrackView.Guarding
        tvProfileName.text = state.wearerName
            ?: view?.circle?.ownerName?.ifBlank { null }
            ?: getString(R.string.label_track_wearer_unknown)

        // Battery: the alert rows' symbol and colour, orange text when low.
        val battery = state.battery
        llProfileBattery.isVisible = battery != null
        if (battery != null) {
            ivProfileBattery.setImageResource(AlertFormatting.batteryIcon(battery))
            ivProfileBattery.imageTintList =
                ColorStateList.valueOf(context.getColor(AlertFormatting.batteryColor(battery)))
            tvProfileBattery.text = getString(
                if (battery.isCharging) R.string.label_alert_battery_level_charging
                else R.string.label_alert_battery_level,
                battery.percent
            )
            tvProfileBattery.setTextColor(
                context.getColor(if (state.profileBatteryLow) R.color.alert_low_battery else R.color.text_primary)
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

        // Status: the Device tab's wording, green while reporting.
        val status = state.profileStatus
        tvProfileStatus.isVisible = status != ProfileStatus.Hidden
        tvProfileStatus.text = when (status) {
            ProfileStatus.Reporting -> getString(R.string.label_device_status_reporting)
            is ProfileStatus.LastSeen ->
                getString(R.string.label_device_status_last_seen, elapsedText(status.elapsed))
            ProfileStatus.LastSeenUnknown -> getString(R.string.label_device_status_last_seen_unknown)
            ProfileStatus.Hidden -> null
        }
        tvProfileStatus.setTextColor(
            context.getColor(if (status == ProfileStatus.Reporting) R.color.success_green else R.color.text_secondary)
        )

        // Check-in: only when the band has ever checked in.
        val checkIn = state.profileCheckIn
        tvProfileCheckIn.isVisible = checkIn != null
        if (checkIn != null) {
            val time = AlertFormatting.clockTime(checkIn.timestamp)
            tvProfileCheckIn.text = getString(R.string.label_track_profile_checkin, time)
            tvProfileCheckIn.contentDescription = getString(R.string.cd_track_profile_checkin, time)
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
     * The profile card's peek: from the sheet's top edge down to where its
     * buttons start, so collapsed it shows the name, the address and the
     * chips, and never a slice of View alerts or See members. Measured,
     * because the chips come and go (a band that has sent nothing has none)
     * and the text grows with the font size. Applied on the next frame,
     * never inside the layout pass that measured it.
     */
    private fun measureProfilePeek() {
        if (!llSheetProfile.isVisible || llProfileActions.height == 0) return
        var top = 0
        var child: View = llProfileActions
        while (child !== sheetPanel) {
            top += child.top
            child = child.parent as? View ?: return
        }
        if (top <= 0 || top == profilePeekPx) return
        profilePeekPx = top
        llSheetProfile.post {
            if (view != null && llSheetProfile.isVisible) applySheetPeek(profilePeekPx)
        }
    }

    /**
     * The sheet's top: the members of the Circle behind the view (the one
     * guarded, or the one the account owns), a tap on any of them or Manage
     * opening the Circle's screen. Hidden when there is no such Circle.
     */
    private fun renderCircleBottomSheet(state: TrackUiState) {
        val hasCircle = state.membersCircleId != null
        llCirclePanel.isVisible = hasCircle

        val peekDp = when {
            state.showProfileSheet -> PROFILE_SHEET_PEEK_DP
            hasCircle -> CIRCLE_SHEET_PEEK_DP
            else -> PERSONAL_SHEET_PEEK_DP
        }
        val peekPx =
            if (state.showProfileSheet && profilePeekPx > 0) profilePeekPx
            else (peekDp * resources.displayMetrics.density).toInt()
        applySheetPeek(peekPx)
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
            displayName = member.displayName,
            photoUrl = member.photoUrl,
            role = member.role,
            deviceId = member.deviceId,
            isCurrentUser = member.isCurrentUser,
            face = BandMarkerFace.ofMember(name = member.displayName, photoUrl = member.photoUrl),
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
                        AlertType.CHECKIN -> getString(R.string.label_track_checkin_header)
                        // Red, amber or green with the panic's answer (2026-12-11),
                        // always with the panic icon, so the stub never hides that
                        // the last thing the band sent was a panic.
                        AlertType.PANIC -> getString(
                            when (state.signalPanicAnswer) {
                                PanicAnswer.ACKNOWLEDGED -> R.string.label_track_signal_panic_acknowledged
                                PanicAnswer.RESOLVED -> R.string.label_track_signal_panic_resolved
                                else -> R.string.label_track_signal_panic
                            }
                        )
                        // "Low battery · 15%", or plain "Low battery" with no reading.
                        AlertType.LOW_BATTERY -> state.signalBatteryPercent
                            ?.let { getString(R.string.label_track_signal_low_battery, it) }
                            ?: getString(AlertFormatting.typeLabel(type))
                        else -> getString(AlertFormatting.typeLabel(type))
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
            TrackSignal.NoBand -> Triple(getString(R.string.label_track_signal_no_band), R.color.text_secondary, R.drawable.ic_info)
            TrackSignal.Loading -> Triple(getString(R.string.label_track_signal_header), R.color.text_hint, R.drawable.ic_history)
            TrackSignal.None -> Triple(getString(R.string.label_track_signal_header), R.color.text_secondary, R.drawable.ic_info)
            TrackSignal.Unavailable -> Triple(getString(R.string.label_track_signal_header), R.color.rule_unmet, R.drawable.ic_warning)
        }
        tvCheckInLabel?.text = header
        // "just now · Ana is on it" for a panic someone acknowledged (Batch C1).
        tvCheckIn.text = signalText(signal).let { time ->
            if (onIt == null) time else getString(R.string.label_track_signal_on_it, time, OnItText.of(context, onIt))
        }

        val color = context.getColor(colorRes)
        ivCheckInStatus?.let { iv ->
            iv.setImageResource(iconRes)
            iv.imageTintList = ColorStateList.valueOf(color)
        }
        flCheckInIndicator?.backgroundTintList =
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, 0x29))

        // The second line: the band has never sent coordinates (so the map is
        // empty), the battery at 20% or below under a check-in or an unanswered
        // panic (in orange), or the last check-in under another signal.
        val lastCheckIn = state.lastCheckInLine
        val batteryLow = state.signalBatteryLow.takeUnless { state.noLocationYet }
        val extra = when {
            state.noLocationYet -> getString(R.string.label_track_signal_no_location)
            batteryLow != null -> getString(R.string.label_track_signal_battery_low, batteryLow.percent)
            lastCheckIn != null -> getString(R.string.label_track_signal_last_checkin, signalText(lastCheckIn))
            else -> null
        }
        llSignalExtra?.isVisible = extra != null
        ivSignalNoLocation?.isVisible = state.noLocationYet
        tvSignalExtra?.text = extra
        tvSignalExtra?.setTextColor(
            context.getColor(if (batteryLow != null) R.color.alert_low_battery else R.color.text_secondary)
        )

        val tappable = signal is TrackSignal.Latest || signal == TrackSignal.NoBand
        cardCheckIn?.isClickable = tappable
        cardCheckIn?.contentDescription = if (extra == null) {
            getString(R.string.cd_track_signal, header, tvCheckIn.text)
        } else {
            getString(R.string.cd_track_signal_with_extra, header, tvCheckIn.text, extra)
        }
    }

    /** The stub's second line. [Elapsed] becomes text here, since a ViewModel cannot reach a `plurals`. */
    private fun signalText(signal: TrackSignal): String = when (signal) {
        TrackSignal.Loading -> getString(R.string.label_track_signal_loading)
        TrackSignal.NoBand -> getString(R.string.action_join_circle)
        TrackSignal.None -> getString(R.string.label_track_signal_none)
        TrackSignal.Unavailable -> getString(R.string.label_track_signal_unavailable)
        is TrackSignal.Latest -> signal.elapsed?.let(::elapsedText)
            ?: getString(R.string.label_track_signal_time_unknown)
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
     * Opens the switcher as a dropdown under the top pill: the own band, then
     * each Circle guarded, then Join a Circle and, when the view has a
     * Circle, Manage. A tap outside or Back closes it.
     */
    private fun showSwitcherDropdown(state: TrackUiState) {
        val menuView = layoutInflater.inflate(R.layout.dialog_circle_switcher, null)
        val density = resources.displayMetrics.density
        val width = minOf(
            (SWITCHER_MAX_WIDTH_DP * density).toInt(),
            resources.displayMetrics.widthPixels - (2 * SWITCHER_SIDE_MARGIN_DP * density).toInt()
        )
        // Focusable, so Back and an outside tap close it.
        val popup = PopupWindow(menuView, width, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.elevation = SWITCHER_ELEVATION_DP * density
        popup.setOnDismissListener { switcherPopup = null }

        val container = menuView.findViewById<LinearLayout>(R.id.ll_circle_switcher_items)
        val strokePx = (2f * density).toInt()

        for (view in state.views) {
            val row = layoutInflater.inflate(R.layout.item_circle_switcher_row, container, false)
            val card = row.findViewById<MaterialCardView>(R.id.card_circle_switcher_row)
            val icon = row.findViewById<ImageView>(R.id.iv_switcher_row_icon)
            val tvTitle = row.findViewById<TextView>(R.id.tv_switcher_row_title)
            val tvSubtitle = row.findViewById<TextView>(R.id.tv_switcher_row_subtitle)
            val ivCheck = row.findViewById<ImageView>(R.id.iv_switcher_row_check)

            when (view) {
                is TrackView.Own -> {
                    icon.setImageResource(R.drawable.ic_watch)
                    tvTitle.setText(R.string.label_circle_personal_mode)
                    tvSubtitle.setText(R.string.label_circle_personal_subtitle)
                }
                is TrackView.Guarding -> {
                    tvTitle.text = wearerLabel(state, view)
                    tvSubtitle.text = resources.getQuantityString(
                        R.plurals.label_circle_members_count,
                        view.circle.memberCount,
                        view.circle.memberCount
                    )
                }
            }
            val isActive = state.selectedView?.key == view.key
            ivCheck.isVisible = isActive
            card.strokeWidth = if (isActive) strokePx else 0
            card.setOnClickListener {
                popup.dismiss()
                viewModel.onViewSelected(view.key)
            }
            container.addView(row)
        }

        menuView.findViewById<View>(R.id.btn_switcher_join_circle).setOnClickListener {
            popup.dismiss()
            viewModel.onJoinCircleClicked()
        }
        // On the own band, one Manage per Circle it owns (they share the
        // band); on a guarded band, that Circle's.
        val btnManage = menuView.findViewById<Button>(R.id.btn_switcher_manage_circle)
        val manageOwned = menuView.findViewById<LinearLayout>(R.id.ll_switcher_manage_owned)
        if (state.selectedView is TrackView.Own) {
            btnManage.isVisible = false
            for (circle in state.ownedCircles) {
                val button = layoutInflater.inflate(
                    R.layout.item_switcher_manage_button, manageOwned, false
                ) as Button
                button.text = getString(R.string.action_manage_circle)
                button.setOnClickListener {
                    popup.dismiss()
                    viewModel.onManageOwnedCircleClicked(circle.id)
                }
                manageOwned.addView(button)
            }
        } else {
            btnManage.isVisible = state.membersCircleId != null
            btnManage.setOnClickListener {
                popup.dismiss()
                viewModel.onManageCircleClicked()
            }
        }

        switcherPopup = popup
        // Centred under the pill.
        popup.showAsDropDown(
            cardWearerSwitcher,
            (cardWearerSwitcher.width - width) / 2,
            (SWITCHER_GAP_DP * density).toInt()
        )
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

        /** The switcher dropdown: its size, shadow and gap under the pill. */
        const val SWITCHER_MAX_WIDTH_DP = 320f
        const val SWITCHER_SIDE_MARGIN_DP = 16f
        const val SWITCHER_ELEVATION_DP = 8f
        const val SWITCHER_GAP_DP = 8f

        /** D5: Cebu City, the default view before the band has ever reported. */
        const val DEFAULT_LAT = 10.3157
        const val DEFAULT_LNG = 123.8854
        const val DEFAULT_ZOOM = 13.0

        /**
         * Street level: used once when the first fix arrives, and as the
         * zoom a re-centre comes back to when the user had zoomed out past it.
         */
        const val FIX_ZOOM = 16.0

        /** How opaque a stale face is ([PinStyle.STALE]). DESIGN: Jul */
        const val STALE_PIN_ALPHA = 0.6f

        /** The "Last seen" label's text size; above the 10 sp floor the credits keep. */
        const val STALE_LABEL_TEXT_SP = 12f

        /** How long the re-centre's pan and zoom take. */
        const val RECENTER_ANIMATION_MS = 600L

        /** Bottom sheet peek height without and with the Circle's members. */
        const val PERSONAL_SHEET_PEEK_DP = 96f
        const val CIRCLE_SHEET_PEEK_DP = 172f

        /**
         * The profile card's peek (2026-12-11) before the card is first laid
         * out; after that it is measured to end above the buttons
         * ([measureProfilePeek]). DESIGN: Jul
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
