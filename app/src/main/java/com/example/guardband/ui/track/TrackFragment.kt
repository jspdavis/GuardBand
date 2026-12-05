package com.example.guardband.ui.track

import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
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
import com.example.guardband.data.model.CircleRole
import com.example.guardband.ui.alert.AlertEvent
import com.example.guardband.ui.alert.AlertFormatting
import com.example.guardband.ui.alert.AlertRow
import com.example.guardband.ui.alert.AlertViewModel
import com.example.guardband.ui.avatar.AvatarImage
import com.example.guardband.ui.circle.CircleManagementActivity
import com.example.guardband.ui.home.HomeViewModel
import com.example.guardband.ui.device.InviteCodeDialogFragment
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.launch
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay

/**
 * Track tab (the default tab): the band's last known position on a map
 * (MapTiler tiles, see [MapTilerTileSource]), the round map controls, and the
 * recent-alerts sheet, a draggable bottom sheet over the map. The check-in
 * pill is the screen's one status line; the band status panel (reporting
 * badge, last seen, battery) was removed on 2026-10-14.
 *
 * View IDs, so the layout can be restyled without touching this file:
 * `track_root`, `track_map_view`, `track_empty_view`, `track_navigate_button`,
 * `track_layers_button`, `track_checkin_pill` (a read-only status, not a
 * button), `track_map_attribution` and `track_map_attribution_info` (the map
 * credits and their ⓘ; see [MapAttribution]), `track_map_logo` (MapTiler's
 * logo, bottom left, never collapsed; white on a dark map, dark on a light
 * one, see [applyLayer]), `space_track_sheet_peek`,
 * `track_recent_alerts_panel` (its own ids
 * are listed on [RecentAlertsPanel]), plus the top bar's `ib_track_settings`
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
    private lateinit var btnFitAll: FloatingActionButton
    private lateinit var btnNavigate: FloatingActionButton
    private lateinit var tvCheckIn: TextView
    private lateinit var cardWearerSwitcher: MaterialCardView
    private lateinit var viewWearerStatusDot: View
    private lateinit var tvWearerStatus: TextView
    private lateinit var tvWearerName: TextView
    private var lastState: TrackUiState? = null
    private var cardCheckIn: View? = null
    private var ivCheckInStatus: ImageView? = null
    private var flCheckInIndicator: View? = null
    private var tvCheckInLabel: TextView? = null
    private lateinit var recentAlerts: RecentAlertsPanel
    private lateinit var attribution: MapAttribution
    private lateinit var mapLogo: ImageView
    private lateinit var markerIcon: BandMarkerIcon

    // Selected Circle member floating card
    private lateinit var cardSelectedMember: MaterialCardView
    private lateinit var selectedMemberAvatar: AvatarImage
    private lateinit var tvSelectedMemberName: TextView
    private lateinit var tvSelectedMemberDetails: TextView
    private lateinit var btnSelectedMemberFocus: Button
    private lateinit var btnSelectedMemberIncident: Button
    private var selectedMemberBoundPhoto: String? = null
    private var selectedMemberBoundInitials: String? = null

    // Circle bottom sheet controls
    private lateinit var spaceSheetPeek: View
    private lateinit var sheetPanel: View
    private var sheetBehavior: BottomSheetBehavior<View>? = null
    private lateinit var llCirclePanel: View
    private lateinit var tvCircleMembersTitle: TextView
    private lateinit var btnCircleManage: Button
    private lateinit var btnSheetModeMembers: MaterialButton
    private lateinit var btnSheetModeAlerts: MaterialButton
    private lateinit var llCircleMembersSection: View
    private lateinit var llCircleMembersBody: View
    private lateinit var progressCircleMembers: View
    private lateinit var tvCircleMembersError: TextView
    private lateinit var tvCircleMembersEmpty: TextView
    private lateinit var llRecentAlertsHeader: View
    private lateinit var llRecentAlertsBody: View
    private lateinit var circleAvatarAdapter: CircleAvatarStripAdapter
    private lateinit var circleMemberAdapter: CircleMemberAdapter
    private var showCircleAlertsTab = false
    private var activeInputDialog: AlertDialog? = null

    // Multi-wearer Circle markers (keyed by uid, updated incrementally)
    private val memberMarkers = mutableMapOf<String, Marker>()
    private val memberMarkerIcons = mutableMapOf<String, BandMarkerIcon>()
    private val memberMarkerDrawables = mutableMapOf<String, Drawable>()
    private val memberMarkerLocations = mutableMapOf<String, Alert.Location>()
    private var appliedCircleId: String? = null
    private var hasFittedCircle = false

    /** The marker's current picture, kept for a marker created after it arrives. */
    private var bandIcon: Drawable? = null

    private val viewModel: TrackViewModel by viewModels { TrackViewModel.Factory }
    private val homeViewModel: HomeViewModel by activityViewModels { HomeViewModel.Factory }

    /**
     * Host-scoped, so the panel and the Alert history screen share one
     * instance and one subscription. See [AlertViewModel].
     */
    private val alertViewModel: AlertViewModel by activityViewModels { AlertViewModel.Factory }

    /** The band's one marker, created on the first fix. */
    private var marker: Marker? = null

    /** Where [marker] is, so a report that repeats its position redraws nothing. */
    private var markerLocation: Alert.Location? = null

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
        viewWearerStatusDot = view.findViewById(R.id.view_wearer_status_dot)
        tvWearerStatus      = view.findViewById(R.id.tv_wearer_status)
        tvWearerName        = view.findViewById(R.id.tv_wearer_name)
        btnFitAll           = view.findViewById(R.id.track_fit_all_button)
        btnNavigate         = view.findViewById(R.id.track_navigate_button)

        cardWearerSwitcher.setOnClickListener {
            lastState?.let { showCircleAndWearerSwitcherDialog(it) }
        }
        btnFitAll.setOnClickListener { viewModel.onFitAllMembersClicked() }

        // Selected Circle member floating card
        cardSelectedMember = view.findViewById(R.id.card_track_selected_member)
        selectedMemberAvatar = AvatarImage(
            view.findViewById(R.id.iv_selected_member_avatar),
            view.findViewById(R.id.tv_selected_member_initials)
        )
        tvSelectedMemberName = view.findViewById(R.id.tv_selected_member_name)
        tvSelectedMemberDetails = view.findViewById(R.id.tv_selected_member_details)
        btnSelectedMemberFocus = view.findViewById(R.id.btn_selected_member_focus)
        btnSelectedMemberIncident = view.findViewById(R.id.btn_selected_member_incident)
        view.findViewById<ImageButton>(R.id.ib_selected_member_close).setOnClickListener {
            viewModel.onCircleMemberSelected(null, focusCamera = false)
        }
        btnSelectedMemberFocus.setOnClickListener {
            lastState?.selectedCircleMember?.let { member ->
                viewModel.onCircleMemberSelected(member.uid, focusCamera = true)
            }
        }
        btnSelectedMemberIncident.setOnClickListener {
            lastState?.selectedCircleMember?.let { member ->
                viewModel.onViewMemberIncidentClicked(member.uid)
            }
        }

        cardCheckIn        = view.findViewById(R.id.card_track_checkin)
        tvCheckIn          = view.findViewById(R.id.track_checkin_pill)
        ivCheckInStatus    = view.findViewById(R.id.iv_track_checkin_status)
        flCheckInIndicator = view.findViewById(R.id.fl_track_checkin_indicator)
        tvCheckInLabel     = view.findViewById(R.id.tv_track_checkin_label)

        spaceSheetPeek = view.findViewById(R.id.space_track_sheet_peek)
        sheetPanel = view.findViewById(R.id.track_recent_alerts_panel)
        sheetBehavior = runCatching { BottomSheetBehavior.from(sheetPanel) }.getOrNull()
        llCirclePanel = sheetPanel.findViewById(R.id.ll_track_circle_panel)
        tvCircleMembersTitle = sheetPanel.findViewById(R.id.tv_track_circle_members_title)
        btnCircleManage = sheetPanel.findViewById(R.id.btn_track_circle_manage)
        btnSheetModeMembers = sheetPanel.findViewById(R.id.btn_sheet_mode_members)
        btnSheetModeAlerts = sheetPanel.findViewById(R.id.btn_sheet_mode_alerts)
        llCircleMembersSection = sheetPanel.findViewById(R.id.ll_track_circle_members_section)
        llCircleMembersBody = sheetPanel.findViewById(R.id.ll_track_circle_members_body)
        progressCircleMembers = sheetPanel.findViewById(R.id.progress_track_circle_members)
        tvCircleMembersError = sheetPanel.findViewById(R.id.tv_track_circle_members_error)
        tvCircleMembersEmpty = sheetPanel.findViewById(R.id.tv_track_circle_members_empty)
        llRecentAlertsHeader = sheetPanel.findViewById(R.id.ll_track_recent_alerts_header)
        llRecentAlertsBody = sheetPanel.findViewById(R.id.ll_track_recent_alerts_body)

        circleAvatarAdapter = CircleAvatarStripAdapter { member ->
            viewModel.onCircleMemberSelected(member.uid, focusCamera = true)
        }
        circleMemberAdapter = CircleMemberAdapter(
            onMemberClick = { member ->
                viewModel.onCircleMemberSelected(member.uid, focusCamera = true)
                sheetBehavior?.state = BottomSheetBehavior.STATE_COLLAPSED
            }
        )
        sheetPanel.findViewById<RecyclerView>(R.id.rv_track_circle_avatars).adapter = circleAvatarAdapter
        sheetPanel.findViewById<RecyclerView>(R.id.rv_track_circle_members).adapter = circleMemberAdapter

        btnCircleManage.setOnClickListener { viewModel.onManageCircleClicked() }
        btnSheetModeMembers.setOnClickListener {
            showCircleAlertsTab = false
            lastState?.let { renderCircleBottomSheet(it) }
        }
        btnSheetModeAlerts.setOnClickListener {
            showCircleAlertsTab = true
            lastState?.let { renderCircleBottomSheet(it) }
        }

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
        view.findViewById<FloatingActionButton>(R.id.track_layers_button)
            .setOnClickListener { showLayerPicker() }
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
                alertViewModel.uiState.collect { state ->
                    recentAlerts.render(state)
                    // The pins come from the sheet's own list: no second listener.
                    viewModel.onAlertsChanged(state.history)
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
        activeInputDialog?.dismiss()
        activeInputDialog = null
        clearCircleMarkers()
        selectedMemberAvatar.dispose()
        selectedMemberBoundPhoto = null
        selectedMemberBoundInitials = null
        mapView.onDetach()
        pinLabelWindow?.onDetach()
        bandBubble?.onDetach()
        attribution.release()
        markerIcon.release()
        marker = null
        markerLocation = null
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
                text.typeface = androidx.core.content.res.ResourcesCompat.getFont(requireContext(), R.font.poppins_semibold)
            } else {
                card.strokeWidth = 0
                card.setStrokeColor(android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT))
                text.setTextColor(textPrimary)
                text.typeface = androidx.core.content.res.ResourcesCompat.getFont(requireContext(), R.font.poppins)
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
        val state = viewModel.uiState.value
        if (state.isCircleMode) {
            val selectedLoc = state.selectedCircleMember?.location
            if (selectedLoc != null && AlertPinSelector.isUsable(selectedLoc)) {
                focusLocation(selectedLoc)
            } else {
                fitCircleMembers(state.circleMembersWithLocation, animate = true)
            }
            return
        }

        val location = state.location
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

    private fun focusLocation(location: Alert.Location) {
        val zoom = maxOf(mapView.zoomLevelDouble, FIX_ZOOM)
        mapView.controller.animateTo(
            GeoPoint(location.lat, location.lng), zoom, RECENTER_ANIMATION_MS
        )
        hasZoomedToFix = true
    }

    private fun fitCircleMembers(members: List<CircleMemberUi>, animate: Boolean = true) {
        val points = members.mapNotNull { m ->
            val loc = m.location ?: return@mapNotNull null
            if (!AlertPinSelector.isUsable(loc)) return@mapNotNull null
            GeoPoint(loc.lat, loc.lng)
        }
        if (points.isEmpty()) return

        if (points.size == 1) {
            val pt = points.first()
            if (animate) {
                mapView.controller.animateTo(pt, FIX_ZOOM, RECENTER_ANIMATION_MS)
            } else {
                mapView.controller.setZoom(FIX_ZOOM)
                mapView.controller.setCenter(pt)
            }
            hasZoomedToFix = true
            return
        }

        val box = BoundingBox.fromGeoPoints(points)
        val latSpan = box.latNorth - box.latSouth
        val lonSpan = box.lonEast - box.lonWest
        if (latSpan < CLOSE_MEMBERS_SPAN_DEG && lonSpan < CLOSE_MEMBERS_SPAN_DEG) {
            val center = box.centerWithDateLine
            if (animate) {
                mapView.controller.animateTo(center, FIX_ZOOM, RECENTER_ANIMATION_MS)
            } else {
                mapView.controller.setZoom(FIX_ZOOM)
                mapView.controller.setCenter(center)
            }
            hasZoomedToFix = true
            return
        }

        val performZoom = {
            val density = resources.displayMetrics.density
            val maxPad = minOf(mapView.width, mapView.height) / 3
            val padding = (CIRCLE_FIT_PADDING_DP * density).toInt().coerceAtMost(maxPad)
            mapView.zoomToBoundingBox(box, animate, padding, FIX_ZOOM, RECENTER_ANIMATION_MS)
            hasZoomedToFix = true
        }
        if (mapView.width > 0 && mapView.height > 0) {
            performZoom()
        } else {
            mapView.post { if (view != null) performZoom() }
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
        if (marker == null && markerLocation == null) return
        marker?.let { mapView.overlays.remove(it) }
        marker = null
        markerLocation = null
        mapView.invalidate()
    }

    // ── Rendering ─────────────────────────────────────────────────────────────

    private fun render(state: TrackUiState) {
        lastState = state
        renderWearerSwitcher(state)
        // D7: a layer change swaps the tile source. Done before markers so they
        // redraw on the new base map; applied only on change so a position-only
        // update never reloads the tiles.
        if (state.selectedLayer != appliedLayer) applyLayer(state.selectedLayer)
        renderEmptyView(state)
        renderCheckIn(state.checkIn)
        btnFitAll.isVisible = state.isCircleMode
        btnFitAll.isEnabled = state.circleMembersWithLocation.isNotEmpty()
        btnNavigate.isEnabled = state.navigateEnabled

        if (state.isCircleMode) {
            removeMarker()
            if (appliedCircleId != state.selectedCircleId) {
                appliedCircleId = state.selectedCircleId
                hasFittedCircle = false
            }
            renderCircleMarkers(state)
            renderSelectedMemberCard(state.selectedCircleMember)
        } else {
            clearCircleMarkers()
            appliedCircleId = null
            hasFittedCircle = false
            cardSelectedMember.isVisible = false
            // Before showFix, so a marker created now gets the face. Draws nothing
            // when the face is the same as last time.
            markerIcon.bind(state.markerFace)
            val location = state.location
            if (location != null) showFix(location) else removeMarker()
        }

        renderCircleBottomSheet(state)
        // Pins before the label, which opens on one of them.
        renderPins(state.alertPins)
        renderPinLabel(state.pinLabel)
        bandBubble?.setIncidentAvailable(!state.isCircleMode && state.bandPanic != null)
    }

    /**
     * Incrementally adds, updates, or removes per-member markers on the shared
     * Circle map without rebuilding the map or hiding non-selected members.
     */
    private fun renderCircleMarkers(state: TrackUiState) {
        val located = state.circleMembersWithLocation
        val wanted = located.associateBy { it.uid }

        // Remove markers for departed members or members with no valid location.
        val existing = memberMarkers.iterator()
        while (existing.hasNext()) {
            val (uid, m) = existing.next()
            if (uid in wanted) continue
            mapView.overlays.remove(m)
            m.onDetach(mapView)
            memberMarkerIcons.remove(uid)?.release()
            memberMarkerDrawables.remove(uid)
            memberMarkerLocations.remove(uid)
            existing.remove()
        }

        var mapDirty = false
        for (member in located) {
            val loc = member.location ?: continue
            val uid = member.uid

            val iconBinder = memberMarkerIcons.getOrPut(uid) {
                BandMarkerIcon(requireContext(), viewLifecycleOwner) { drawable ->
                    memberMarkerDrawables[uid] = drawable
                    memberMarkers[uid]?.let { m ->
                        m.icon = drawable
                        mapView.invalidate()
                    }
                }
            }
            val style = when {
                member.isPanic -> BandMarkerIcon.RingStyle.PANIC
                uid == state.selectedCircleMemberUid -> BandMarkerIcon.RingStyle.SELECTED
                else -> BandMarkerIcon.RingStyle.NORMAL
            }
            iconBinder.bind(member.face, style)

            val m = memberMarkers.getOrPut(uid) {
                Marker(mapView).apply {
                    relatedObject = uid
                    memberMarkerDrawables[uid]?.let { this.icon = it }
                    setAnchor(iconBinder.anchorU, iconBinder.anchorV)
                    setInfoWindow(null)
                    setPanToView(false)
                    setOnMarkerClickListener { tapped, _ ->
                        (tapped.relatedObject as? String)?.let {
                            viewModel.onCircleMemberSelected(it, focusCamera = true)
                        }
                        true
                    }
                    addUnderTapWatcher(this)
                }
            }

            if (memberMarkerLocations[uid] != loc) {
                memberMarkerLocations[uid] = loc
                m.position = GeoPoint(loc.lat, loc.lng)
                mapDirty = true
            }
        }

        if (!hasFittedCircle && located.isNotEmpty()) {
            hasFittedCircle = true
            fitCircleMembers(located, animate = false)
        } else if (mapDirty) {
            mapView.invalidate()
        }
    }

    private fun clearCircleMarkers() {
        if (memberMarkers.isEmpty() && memberMarkerIcons.isEmpty()) return
        memberMarkers.values.forEach { m ->
            mapView.overlays.remove(m)
            m.onDetach(mapView)
        }
        memberMarkers.clear()
        memberMarkerIcons.values.forEach { it.release() }
        memberMarkerIcons.clear()
        memberMarkerDrawables.clear()
        memberMarkerLocations.clear()
        mapView.invalidate()
    }

    private fun renderSelectedMemberCard(member: CircleMemberUi?) {
        cardSelectedMember.isVisible = member != null
        if (member == null) return

        val context = requireContext()
        val name = member.displayName.ifBlank { getString(R.string.label_track_wearer_unknown) }
        tvSelectedMemberName.text = if (member.isCurrentUser) {
            "$name (${getString(R.string.label_circle_member_you)})"
        } else {
            name
        }

        val status = CircleMemberFormatting.statusText(context, member)
        val band = member.deviceId?.let { getString(R.string.label_circle_member_band, it) }
            ?: getString(R.string.label_circle_member_no_band)
        val battery = CircleMemberFormatting.batterySummary(context, member)
        val parts = listOfNotNull(status, band, battery)
        tvSelectedMemberDetails.text = parts.joinToString(" · ")

        btnSelectedMemberFocus.isEnabled = member.hasFix
        btnSelectedMemberIncident.isVisible = member.isPanic

        if (selectedMemberBoundPhoto != member.face.photoUrl ||
            selectedMemberBoundInitials != member.face.initials
        ) {
            selectedMemberBoundPhoto = member.face.photoUrl
            selectedMemberBoundInitials = member.face.initials
            selectedMemberAvatar.show(member.face.photoUrl, member.face.initials)
        }
    }

    private fun renderCircleBottomSheet(state: TrackUiState) {
        val circleMode = state.isCircleMode
        llCirclePanel.isVisible = circleMode

        val peekDp = if (circleMode) CIRCLE_SHEET_PEEK_DP else PERSONAL_SHEET_PEEK_DP
        val peekPx = (peekDp * resources.displayMetrics.density).toInt()
        sheetBehavior?.peekHeight = peekPx
        if (spaceSheetPeek.layoutParams.height != peekPx) {
            spaceSheetPeek.layoutParams = spaceSheetPeek.layoutParams.apply { height = peekPx }
        }

        if (!circleMode) {
            llRecentAlertsHeader.isVisible = true
            llRecentAlertsBody.isVisible = true
            return
        }

        val members = state.circleMembers
        tvCircleMembersTitle.text = getString(R.string.label_circle_members_header, members.size)
        circleAvatarAdapter.submitMembers(members, state.selectedCircleMemberUid)

        val showAlerts = showCircleAlertsTab
        btnSheetModeMembers.isChecked = !showAlerts
        btnSheetModeAlerts.isChecked = showAlerts
        llCircleMembersSection.isVisible = !showAlerts
        llCircleMembersBody.isVisible = !showAlerts
        llRecentAlertsHeader.isVisible = showAlerts
        llRecentAlertsBody.isVisible = showAlerts

        if (!showAlerts) {
            progressCircleMembers.isVisible = state.isCircleMembersLoading
            val error = state.circleMembersError
            tvCircleMembersError.isVisible = error != null && members.isEmpty()
            if (error != null) tvCircleMembersError.text = error
            tvCircleMembersEmpty.isVisible =
                !state.isCircleMembersLoading && error == null && members.isEmpty()
            val isAdmin = members.any { it.isCurrentUser && it.role == CircleRole.ADMIN }
            circleMemberAdapter.submitMembers(members, state.selectedCircleMemberUid, isAdmin = isAdmin)
        }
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
     * Binds the dedicated last check-in status indicator, label, and timestamp.
     */
    private fun renderCheckIn(status: CheckInStatus) {
        val context = context ?: return
        tvCheckInLabel?.text = getString(R.string.label_track_checkin_header)
        tvCheckIn.text = checkInText(status)

        val (iconRes, colorRes) = when (status) {
            is CheckInStatus.Received -> Pair(R.drawable.ic_check_circle, R.color.alert_checkin)
            CheckInStatus.Loading -> Pair(R.drawable.ic_history, R.color.text_hint)
            CheckInStatus.None -> Pair(R.drawable.ic_info, R.color.text_secondary)
            CheckInStatus.Unavailable -> Pair(R.drawable.ic_warning, R.color.rule_unmet)
        }

        ivCheckInStatus?.let { iv ->
            iv.setImageResource(iconRes)
            iv.imageTintList = ColorStateList.valueOf(context.getColor(colorRes))
        }

        flCheckInIndicator?.let { fl ->
            fl.backgroundTintList = ColorStateList.valueOf(
                ColorUtils.setAlphaComponent(context.getColor(colorRes), 0x29)
            )
        }

        cardCheckIn?.contentDescription =
            "${getString(R.string.label_track_checkin_header)}: ${tvCheckIn.text}"
    }

    /**
     * The pill's text; a status, so there is no click to wire. [Elapsed] is
     * turned into text here rather than in the ViewModel, which holds no
     * Context and so cannot reach a `plurals`.
     */
    private fun checkInText(status: CheckInStatus): String = when (status) {
        CheckInStatus.Loading -> getString(R.string.label_track_checkin_loading)
        CheckInStatus.None -> getString(R.string.label_track_checkin_none)
        CheckInStatus.Unavailable -> getString(R.string.label_track_checkin_unavailable)
        is CheckInStatus.Received -> when (val elapsed = status.elapsed) {
            null -> getString(R.string.label_track_checkin_time_unknown)
            is Elapsed.Seconds -> getString(R.string.label_alert_just_now)
            is Elapsed.Minutes -> quantity(R.plurals.label_alert_minutes_ago, elapsed.value)
            is Elapsed.Hours -> quantity(R.plurals.label_alert_hours_ago, elapsed.value)
            is Elapsed.Days -> quantity(R.plurals.label_track_checkin_days, elapsed.value)
        }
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
            state.isCircleMode -> when {
                state.isCircleMembersLoading -> null
                state.circleMembersError != null -> state.circleMembersError
                state.circleMembers.isEmpty() -> getString(R.string.label_circle_empty_members)
                state.circleMembersWithLocation.isEmpty() && state.circleMembers.none { it.isLoading } ->
                    getString(R.string.label_circle_empty_locations)
                else -> null
            }
            state.isLoading -> null
            state.errorMessage != null -> state.errorMessage
            !state.hasReported -> getString(R.string.label_track_never_reported)
            !state.hasFix -> getString(R.string.label_track_no_fix)
            else -> null
        }

        tvEmpty.visibility = if (message == null) View.GONE else View.VISIBLE
        if (message != null) tvEmpty.text = message
    }

    // ── Circle & Wearer switcher (Life360 style) ──────────────────────────────

    /**
     * Renders the top-bar pill with either the active Circle name + member
     * count or the active individual wearer's name, plus its live status badge.
     */
    private fun renderWearerSwitcher(state: TrackUiState) {
        val context = requireContext()
        val activeCircle = state.activeCircle
        val status: WearerLiveStatus

        if (activeCircle != null) {
            val count = maxOf(activeCircle.memberCount, state.circleMembers.size)
            tvWearerName.text = getString(R.string.label_circle_pill_count, activeCircle.name, count)
            status = state.circleAggregateStatus
        } else {
            tvWearerName.text = state.currentWearerName ?: getString(R.string.label_track_my_band)
            status = state.currentWearerStatus
        }

        when (status) {
            WearerLiveStatus.PANIC -> {
                tvWearerStatus.setText(R.string.status_wearer_panic)
                tvWearerStatus.setTextColor(context.getColor(R.color.alert_panic))
                viewWearerStatusDot.backgroundTintList =
                    ColorStateList.valueOf(context.getColor(R.color.alert_panic))
            }
            WearerLiveStatus.OFFLINE -> {
                tvWearerStatus.setText(R.string.status_wearer_offline)
                tvWearerStatus.setTextColor(context.getColor(R.color.text_secondary))
                viewWearerStatusDot.backgroundTintList =
                    ColorStateList.valueOf(context.getColor(R.color.text_secondary))
            }
            WearerLiveStatus.SAFE -> {
                tvWearerStatus.setText(R.string.status_wearer_safe)
                tvWearerStatus.setTextColor(context.getColor(R.color.alert_checkin))
                viewWearerStatusDot.backgroundTintList =
                    ColorStateList.valueOf(context.getColor(R.color.alert_checkin))
            }
        }
    }

    /**
     * Opens the Life360-style Circle & Monitoring switcher bottom sheet:
     * switch between Circles, Personal mode ("My Band"), Create/Join Circle,
     * Manage active Circle, or switch individual connected wearers.
     */
    private fun showCircleAndWearerSwitcherDialog(state: TrackUiState) {
        val dialog = BottomSheetDialog(
            requireContext(),
            R.style.ThemeOverlay_GuardBand_BottomSheetDialog
        )
        val sheetView = layoutInflater.inflate(R.layout.dialog_circle_switcher, null)
        dialog.setContentView(sheetView)

        sheetView.findViewById<View>(R.id.btn_close_circle_switcher).setOnClickListener {
            dialog.dismiss()
        }

        val container = sheetView.findViewById<LinearLayout>(R.id.ll_circle_switcher_items)
        val strokePx = (2f * resources.displayMetrics.density).toInt()

        // 1. All user Circles
        for (circle in state.circles) {
            val row = layoutInflater.inflate(R.layout.item_circle_switcher_row, container, false)
            val card = row.findViewById<MaterialCardView>(R.id.card_circle_switcher_row)
            val tvTitle = row.findViewById<TextView>(R.id.tv_switcher_row_title)
            val tvSubtitle = row.findViewById<TextView>(R.id.tv_switcher_row_subtitle)
            val ivCheck = row.findViewById<ImageView>(R.id.iv_switcher_row_check)

            val isActive = state.selectedCircleId == circle.id
            tvTitle.text = circle.name
            tvSubtitle.text = resources.getQuantityString(
                R.plurals.label_circle_members_count,
                circle.memberCount,
                circle.memberCount
            )
            ivCheck.isVisible = isActive
            card.strokeWidth = if (isActive) strokePx else 0
            card.setOnClickListener {
                dialog.dismiss()
                viewModel.onCircleSelected(circle.id)
            }
            container.addView(row)
        }

        // 2. Personal "My Band" mode
        val personalRow = layoutInflater.inflate(R.layout.item_circle_switcher_row, container, false)
        val personalCard = personalRow.findViewById<MaterialCardView>(R.id.card_circle_switcher_row)
        val personalIcon = personalRow.findViewById<ImageView>(R.id.iv_switcher_row_icon)
        val personalTitle = personalRow.findViewById<TextView>(R.id.tv_switcher_row_title)
        val personalSubtitle = personalRow.findViewById<TextView>(R.id.tv_switcher_row_subtitle)
        val personalCheck = personalRow.findViewById<ImageView>(R.id.iv_switcher_row_check)

        val isPersonalActive = !state.isCircleMode
        personalIcon.setImageResource(R.drawable.ic_watch)
        personalTitle.setText(R.string.label_circle_personal_mode)
        personalSubtitle.setText(R.string.label_circle_personal_subtitle)
        personalCheck.isVisible = isPersonalActive
        personalCard.strokeWidth = if (isPersonalActive) strokePx else 0
        personalCard.setOnClickListener {
            dialog.dismiss()
            viewModel.onCircleSelected(null)
        }
        container.addView(personalRow)

        // 3. Actions
        sheetView.findViewById<View>(R.id.btn_switcher_create_circle).setOnClickListener {
            dialog.dismiss()
            showCreateCircleDialog()
        }
        sheetView.findViewById<View>(R.id.btn_switcher_join_circle).setOnClickListener {
            dialog.dismiss()
            showJoinCircleDialog()
        }

        val btnManage = sheetView.findViewById<Button>(R.id.btn_switcher_manage_circle)
        btnManage.isVisible = state.isCircleMode
        btnManage.setOnClickListener {
            dialog.dismiss()
            viewModel.onManageCircleClicked()
        }

        sheetView.findViewById<View>(R.id.btn_switcher_individual_wearers).setOnClickListener {
            dialog.dismiss()
            showWearerSwitcherDialog(state)
        }

        dialog.show()
    }

    private fun showCreateCircleDialog() {
        viewModel.clearCircleDialogState()
        val dialogView = layoutInflater.inflate(R.layout.dialog_create_circle, null)
        val etName = dialogView.findViewById<TextInputEditText>(R.id.et_circle_name)
        val tvError = dialogView.findViewById<TextView>(R.id.tv_create_circle_error)
        val progress = dialogView.findViewById<View>(R.id.progress_create_circle)

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.title_create_circle)
            .setView(dialogView)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.btn_create_circle, null)
            .create()

        val stateJob = viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    progress.isVisible = state.circleDialogBusy
                    tvError.isVisible = state.circleDialogError != null
                    tvError.text = state.circleDialogError
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = !state.circleDialogBusy
                }
            }
        }
        dialog.setOnDismissListener {
            stateJob.cancel()
            activeInputDialog = null
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                viewModel.createCircle(etName.text?.toString().orEmpty())
            }
        }
        activeInputDialog = dialog
        dialog.show()
    }

    private fun showJoinCircleDialog() {
        viewModel.clearCircleDialogState()
        val dialogView = layoutInflater.inflate(R.layout.dialog_join_circle, null)
        val etCode = dialogView.findViewById<TextInputEditText>(R.id.et_join_circle_code)
        val tvError = dialogView.findViewById<TextView>(R.id.tv_join_circle_error)
        val progress = dialogView.findViewById<View>(R.id.progress_join_circle)

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.title_join_circle)
            .setView(dialogView)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.btn_join_circle, null)
            .create()

        val stateJob = viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    progress.isVisible = state.circleDialogBusy
                    tvError.isVisible = state.circleDialogError != null
                    tvError.text = state.circleDialogError
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = !state.circleDialogBusy
                }
            }
        }
        dialog.setOnDismissListener {
            stateJob.cancel()
            activeInputDialog = null
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                viewModel.joinCircle(etCode.text?.toString().orEmpty())
            }
        }
        activeInputDialog = dialog
        dialog.show()
    }

    /**
     * Opens the Life360-style dropdown dialog showing all wearers linked to this
     * watcher, with the active selection marked, and a quick action button
     * "+ Connect New Wearer" at the bottom.
     */
    private fun showWearerSwitcherDialog(state: TrackUiState) {
        val items = mutableListOf<CharSequence>()
        val uids = mutableListOf<String?>()

        // 1. My Band (the account's own band / default rule)
        items.add(getString(R.string.label_track_my_band))
        uids.add(null)

        // 2. All connected wearers
        for (wearer in state.connectedWearers) {
            val name = wearer.displayName.ifEmpty { getString(R.string.label_track_wearer_unknown) }
            // No claimed band yet: listed, but picking it only says why.
            items.add(
                if (wearer.deviceId == null) getString(R.string.label_track_wearer_no_band, name) else name
            )
            uids.add(wearer.wearerUid)
        }

        // 3. Quick action item at the bottom: "+ Connect New Wearer"
        val connectNewIndex = items.size
        items.add(getString(R.string.action_connect_new_wearer))

        // Find currently checked item
        val checkedIndex = if (state.selectedWearerUid == null) {
            0
        } else {
            val idx = uids.indexOf(state.selectedWearerUid)
            if (idx >= 0) idx else 0
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.title_wearer_switcher)
            .setSingleChoiceItems(items.toTypedArray(), checkedIndex) { dialog, which ->
                dialog.dismiss()
                if (which == connectNewIndex) {
                    InviteCodeDialogFragment().show(childFragmentManager, InviteCodeDialogFragment.TAG)
                } else {
                    viewModel.onWearerSelected(uids[which])
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ── Events ────────────────────────────────────────────────────────────────

    private fun handleEvent(event: TrackEvent) {
        when (event) {
            is TrackEvent.ShowMessage ->
                Toast.makeText(requireContext(), event.text, Toast.LENGTH_SHORT).show()
            // A panic pin, or "View incident" on the band's bubble.
            is TrackEvent.OpenIncident -> homeViewModel.onOpenIncident(event.panic)
            is TrackEvent.FocusLocation -> {
                followBand = false
                focusLocation(event.location)
            }
            TrackEvent.FitAllMembers -> {
                followBand = false
                lastState?.let { fitCircleMembers(it.circleMembersWithLocation, animate = true) }
            }
            is TrackEvent.CircleDialogSucceeded -> {
                activeInputDialog?.dismiss()
                activeInputDialog = null
                Toast.makeText(
                    requireContext(),
                    getString(R.string.toast_circle_joined, event.circleName),
                    Toast.LENGTH_SHORT
                ).show()
            }
            is TrackEvent.OpenCircleManagement -> {
                startActivity(CircleManagementActivity.intent(requireContext(), event.circleId))
            }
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

        /** How long the re-centre's pan and zoom take. */
        const val RECENTER_ANIMATION_MS = 600L

        /** Padding and close-member threshold for Fit All Members. */
        const val CIRCLE_FIT_PADDING_DP = 96f
        const val CLOSE_MEMBERS_SPAN_DEG = 0.002

        /** Bottom sheet peek height in Personal vs Circle mode. */
        const val PERSONAL_SHEET_PEEK_DP = 96f
        const val CIRCLE_SHEET_PEEK_DP = 172f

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
