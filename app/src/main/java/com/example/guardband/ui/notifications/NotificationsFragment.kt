package com.example.guardband.ui.notifications

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import androidx.transition.AutoTransition
import androidx.transition.Fade
import androidx.transition.TransitionManager
import com.example.guardband.R
import com.example.guardband.ui.alert.AlertHistoryAdapter
import com.example.guardband.ui.alert.AlertTimeStyle
import com.example.guardband.ui.alert.AlertUiState
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Notifications, pushed from the Track tab's bell icon; the Home host hides
 * the bottom bar while it is visible.
 *
 * **Three pages** (2026-12-15, [NotificationsPage]): it opens on a menu of
 * two rows, Inbox then Alerts. Alerts is the band's non-tracking alert
 * history, newest first, grouped under day headings, with the filter chips.
 * Inbox is messages from the GuardBand team: nothing sends any yet, so it
 * shows its empty state. The top bar's title names the page. Back (the key
 * or the arrow) on a page returns to the menu, through [backToMenu], which
 * is enabled only while a page shows and the screen is not hidden, and is
 * registered on resume so it is asked before the host's; Back on the menu
 * is the host's. Hiding the screen puts it back on the menu.
 *
 * Uses its own fragment-scoped [NotificationsViewModel] so the subscription
 * is released the moment the user navigates back, rather than persisting
 * for the life of the Home host. The inbox and the Alert history screen are
 * never open simultaneously, so the extra listener is fine.
 *
 * Reuses [AlertHistoryAdapter] (rows + day headers) and `item_alert.xml`
 * unchanged. Times are shown relative ("5 min ago") because inbox rows are
 * not grouped under a day heading that supplies the date context.
 *
 * **Filter chips** (2026-12-11): All, Panic, Check-in, Low battery
 * ([NotificationsViewModel.filter]) narrow the loaded list; a day left with
 * no alert loses its heading, and a filter with nothing in it says so.
 *
 * View ids: ib_notifications_back, tv_notifications_title,
 * sv_notifications_menu, row_notifications_inbox, row_notifications_alerts,
 * ll_notifications_inbox, ll_notifications_inbox_empty,
 * hsv_notifications_filter, cg_notifications_filter,
 * chip_notifications_filter_all, chip_notifications_filter_panic,
 * chip_notifications_filter_checkin, chip_notifications_filter_low_battery,
 * notifications_progress, notifications_error_view,
 * notifications_error_message, notifications_retry_button,
 * notifications_list, ll_notifications_empty, tv_notifications_empty.
 */
class NotificationsFragment : Fragment(R.layout.fragment_notifications) {

    private lateinit var progressBar: ProgressBar
    private lateinit var errorView: View
    private lateinit var tvErrorMessage: TextView
    private lateinit var btnRetry: Button
    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyView: View
    private lateinit var tvEmpty: TextView
    private lateinit var filterRow: View
    private lateinit var filterGroup: ChipGroup
    private lateinit var tvTitle: TextView
    private lateinit var menuView: View
    private lateinit var inboxView: View
    private var rootContainer: ViewGroup? = null
    private var lastRenderedPage: NotificationsPage? = null
    private var lastRenderedFilter: InboxFilter? = null

    /** Back on the Inbox or Alerts page: to the menu, not out of the screen. */
    private val backToMenu = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            viewModel.onBack()
        }
    }

    private val viewModel: NotificationsViewModel by viewModels { NotificationsViewModel.Factory }

    private val adapter = AlertHistoryAdapter(AlertTimeStyle.RELATIVE)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<ImageButton>(R.id.ib_notifications_back).setOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }
        tvTitle   = view.findViewById(R.id.tv_notifications_title)
        rootContainer = view as? ViewGroup
        menuView  = view.findViewById(R.id.sv_notifications_menu)
        inboxView = view.findViewById(R.id.ll_notifications_inbox)
        view.findViewById<View>(R.id.row_notifications_inbox).setOnClickListener {
            viewModel.onPageSelected(NotificationsPage.INBOX)
        }
        view.findViewById<View>(R.id.row_notifications_alerts).setOnClickListener {
            viewModel.onPageSelected(NotificationsPage.ALERTS)
        }

        progressBar    = view.findViewById(R.id.notifications_progress)
        errorView      = view.findViewById(R.id.notifications_error_view)
        tvErrorMessage = view.findViewById(R.id.notifications_error_message)
        btnRetry       = view.findViewById(R.id.notifications_retry_button)
        recyclerView   = view.findViewById(R.id.notifications_list)
        emptyView      = view.findViewById(R.id.ll_notifications_empty)
        tvEmpty        = view.findViewById(R.id.tv_notifications_empty)

        recyclerView.adapter = adapter

        filterRow   = view.findViewById(R.id.hsv_notifications_filter)
        filterGroup = view.findViewById(R.id.cg_notifications_filter)
        filterGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            checkedIds.firstOrNull()?.let(::filterOf)?.let(viewModel::onFilterSelected)
        }

        btnRetry.setOnClickListener { viewModel.onRetryClicked() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(viewModel.uiState, viewModel.filter, viewModel.page, ::Triple)
                    .collect { (state, filter, page) -> render(state, filter, page) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect(::handleEvent)
            }
        }
    }

    /**
     * [backToMenu] is added here, not with the view's lifecycle: the host's
     * Back is re-added each time the Activity starts, after the Fragment's
     * view has started, and the newest callback is asked first. Added on
     * resume, it always comes after the host's.
     */
    override fun onResume() {
        super.onResume()
        requireActivity().onBackPressedDispatcher.addCallback(backToMenu)
        updateBackToMenu()
    }

    override fun onPause() {
        backToMenu.remove()
        super.onPause()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        // Hidden, Back belongs to whatever the host shows now.
        if (hidden) viewModel.onLeft()
        updateBackToMenu()
    }

    private fun updateBackToMenu() {
        backToMenu.isEnabled = !isHidden && viewModel.page.value != NotificationsPage.MENU
    }

    private fun render(state: AlertUiState, filter: InboxFilter, page: NotificationsPage) {
        val root = rootContainer
        if (root != null && lastRenderedPage != null) {
            when {
                lastRenderedPage != page -> TransitionManager.beginDelayedTransition(
                    root,
                    Fade().apply {
                        duration = PAGE_TRANSITION_MS
                        interpolator = FastOutSlowInInterpolator()
                    }
                )
                page == NotificationsPage.ALERTS && lastRenderedFilter != filter ->
                    TransitionManager.beginDelayedTransition(
                        root,
                        AutoTransition().apply {
                            duration = FILTER_TRANSITION_MS
                            interpolator = FastOutSlowInInterpolator()
                        }
                    )
            }
        }
        lastRenderedPage = page
        lastRenderedFilter = filter

        tvTitle.setText(titleOf(page))
        menuView.visibility = if (page == NotificationsPage.MENU) View.VISIBLE else View.GONE
        inboxView.visibility = if (page == NotificationsPage.INBOX) View.VISIBLE else View.GONE
        updateBackToMenu()
        renderAlerts(state, filter, page == NotificationsPage.ALERTS)
    }

    /** The Alerts page: every view of it is gone while another page shows. */
    private fun renderAlerts(state: AlertUiState, filter: InboxFilter, shown: Boolean) {
        progressBar.visibility = if (shown && state.isLoading) View.VISIBLE else View.GONE

        val error = state.errorMessage?.takeIf { shown }
        errorView.visibility = if (error != null) View.VISIBLE else View.GONE
        if (error != null) tvErrorMessage.text = error

        // There are alerts to filter: the chips show, whatever is selected.
        val hasAlerts = shown && !state.isLoading && state.errorMessage == null &&
            state.emptyMessage == null
        filterRow.visibility = if (hasAlerts) View.VISIBLE else View.GONE
        val chipId = chipOf(filter)
        if (filterGroup.checkedChipId != chipId) filterGroup.check(chipId)

        // historyItems() groups the non-tracking history under day headings.
        val items = state.historyItems(include = filter::matches)
        val empty = when {
            !shown || state.isLoading || error != null -> null
            state.emptyMessage != null -> state.emptyMessage
            items.isEmpty() -> getString(emptyTextOf(filter))
            else -> null
        }
        emptyView.visibility = if (empty != null) View.VISIBLE else View.GONE
        if (empty != null) tvEmpty.text = empty

        val showList = hasAlerts && items.isNotEmpty()
        recyclerView.visibility = if (showList) View.VISIBLE else View.GONE
        adapter.submitList(items)
    }

    private fun titleOf(page: NotificationsPage): Int = when (page) {
        NotificationsPage.MENU -> R.string.label_notifications_title
        NotificationsPage.INBOX -> R.string.label_notifications_inbox_title
        NotificationsPage.ALERTS -> R.string.label_notifications_alerts_title
    }

    private fun filterOf(chipId: Int): InboxFilter? = when (chipId) {
        R.id.chip_notifications_filter_all -> InboxFilter.ALL
        R.id.chip_notifications_filter_panic -> InboxFilter.PANIC
        R.id.chip_notifications_filter_checkin -> InboxFilter.CHECKIN
        R.id.chip_notifications_filter_low_battery -> InboxFilter.LOW_BATTERY
        else -> null
    }

    private fun chipOf(filter: InboxFilter): Int = when (filter) {
        InboxFilter.ALL -> R.id.chip_notifications_filter_all
        InboxFilter.PANIC -> R.id.chip_notifications_filter_panic
        InboxFilter.CHECKIN -> R.id.chip_notifications_filter_checkin
        InboxFilter.LOW_BATTERY -> R.id.chip_notifications_filter_low_battery
    }

    /** All never reaches here with nothing: the inbox's own empty state covers it. */
    private fun emptyTextOf(filter: InboxFilter): Int = when (filter) {
        InboxFilter.ALL -> R.string.label_notifications_empty
        InboxFilter.PANIC -> R.string.label_notifications_filter_empty_panic
        InboxFilter.CHECKIN -> R.string.label_notifications_filter_empty_checkin
        InboxFilter.LOW_BATTERY -> R.string.label_notifications_filter_empty_low_battery
    }

    private fun handleEvent(event: NotificationsEvent) {
        when (event) {
            is NotificationsEvent.ShowMessage ->
                Toast.makeText(requireContext(), event.text, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val PAGE_TRANSITION_MS = 180L
        const val FILTER_TRANSITION_MS = 150L
    }
}
