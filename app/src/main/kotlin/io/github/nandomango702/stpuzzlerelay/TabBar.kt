package io.github.nandomango702.stpuzzlerelay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.preference.PreferenceManager
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants
import io.github.nandomango702.stpuzzlerelay.databinding.TabBarBinding
import io.github.nandomango702.stpuzzlerelay.playlist.PlaylistsActivity

/**
 * The home tab bar (v0.8.0): Dashboard, Games, Playlists,
 * Stats. Shared by the dashboard and the chooser. The leftmost tab is
 * the home screen: the dashboard-home toggle swaps Dashboard and
 * Games there, and the swapped-in screen is the one the app opens on.
 * Both home screens are singleTask, so a tab tap reuses the existing
 * instance and the back stack stays at most two deep — Back from the
 * chooser lands on the dashboard, Back from the dashboard exits.
 * The current tab is tinted and bolded, and marked selected so
 * TalkBack announces it.
 */
object TabBar {

    enum class Tab { DASHBOARD, GAMES, PLAYLISTS, STATS }

    /**
     * The wide shell breakpoint (web parity, 2026-12-01): at this
     * width and up, the layout-w560dp variants stand the tab bar up
     * as a left sidebar instead of a bottom bar. The activities key
     * their inset handling off the same test, so the bar and the
     * code never disagree about which form is on screen.
     */
    const val WIDE_SHELL_MIN_WIDTH_DP = 560

    /** Width of the wide shell's sidebar; layout-w560dp/tab_bar.xml
     * carries the same 96dp. Code that measures the content pane
     * (e.g. the chooser's column maths) must subtract it. */
    const val SIDEBAR_WIDTH_DP = 96

    fun isWideShell(resources: android.content.res.Resources): Boolean =
        resources.configuration.screenWidthDp >= WIDE_SHELL_MIN_WIDTH_DP

    /** The user's sidebar side (Settings → Sidebar side). */
    fun sidebarOnRight(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getString(PrefsConstants.SIDEBAR_SIDE_KEY, "left") == "right"

    /**
     * Stands the tab bar on the user's chosen side. In the wide
     * shell the bar is a direct child of a horizontal root — first
     * child is the left sidebar, last child the right one — so this
     * just moves it within its parent. A no-op outside the wide
     * shell, when the parent is not the wide horizontal root, and
     * when the bar already sits on the chosen side. Called from
     * onCreate and onResume, so flipping the setting and coming
     * back lands immediately.
     */
    fun applySidebarSide(activity: Activity, barRoot: View) {
        if (!isWideShell(activity.resources)) return
        val parent = barRoot.parent as? ViewGroup ?: return
        if (parent !is LinearLayout) return
        if (parent.orientation != LinearLayout.HORIZONTAL) return
        val target = if (sidebarOnRight(activity)) parent.childCount - 1 else 0
        if (parent.indexOfChild(barRoot) != target) {
            parent.removeView(barRoot)
            parent.addView(barRoot, target)
        }
    }

    /**
     * Intent extra: land on the chooser even when the dashboard is
     * home. The Games tab sets this — without it, a fresh chooser
     * instance with a bare (action-null) intent would route straight
     * back to the dashboard.
     */
    const val EXTRA_OPEN_CHOOSER = "open_chooser"

    /** The tab order on screen: the home screen sits at the far left. */
    fun tabOrder(dashboardHome: Boolean): List<Tab> =
        if (dashboardHome) {
            listOf(Tab.DASHBOARD, Tab.GAMES, Tab.PLAYLISTS, Tab.STATS)
        } else {
            listOf(Tab.GAMES, Tab.DASHBOARD, Tab.PLAYLISTS, Tab.STATS)
        }

    fun bind(activity: Activity, bar: TabBarBinding, current: Tab, dashboardHome: Boolean) {
        val tabs = listOf(
            Tab.DASHBOARD to Triple(bar.tabDashboard, bar.tabDashboardIcon, bar.tabDashboardLabel),
            Tab.GAMES to Triple(bar.tabGames, bar.tabGamesIcon, bar.tabGamesLabel),
            Tab.PLAYLISTS to Triple(bar.tabPlaylists, bar.tabPlaylistsIcon, bar.tabPlaylistsLabel),
            Tab.STATS to Triple(bar.tabStats, bar.tabStatsIcon, bar.tabStatsLabel),
        )
        val order = tabOrder(dashboardHome)
        val byTab = tabs.toMap()
        // Reorder the tab views so the home screen sits at the far left.
        bar.root.removeAllViews()
        for (tab in order) bar.root.addView(byTab.getValue(tab).first)
        for ((tab, triple) in tabs) {
            val (view, icon, label) = triple
            val active = tab == current
            // Selected state drives the icon tint, the label colour (both
            // stateful colour lists) and TalkBack's "selected" announcement.
            view.isSelected = active
            icon.isSelected = active
            label.isSelected = active
            view.contentDescription = label.text
            label.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            if (!active) {
                view.setOnClickListener { goTo(activity, tab) }
            } else {
                view.setOnClickListener(null)
            }
        }
    }

    private fun goTo(activity: Activity, tab: Tab) {
        when (tab) {
            Tab.DASHBOARD -> activity.startActivity(
                Intent(activity, DashboardActivity::class.java),
            )
            Tab.GAMES -> activity.startActivity(
                Intent(activity, GameChooser::class.java).apply {
                    putExtra(EXTRA_OPEN_CHOOSER, true)
                },
            )
            Tab.PLAYLISTS -> activity.startActivity(
                Intent(activity, PlaylistsActivity::class.java),
            )
            Tab.STATS -> activity.startActivity(
                Intent(activity, StatsActivity::class.java),
            )
        }
        // Round 1 fixes, round 9: the tab bar is the same include in
        // every home activity, so a tab tap must not slide it — kill
        // the default activity transition and the bar stays put while
        // only the content above it changes.
        activity.overridePendingTransition(0, 0)
    }
}

/** The top bar shared by the home screens (v0.8.0): Settings and Help. */
object TopBar {

    /** Inflates the Settings / Help menu into the toolbar. */
    fun onCreateOptionsMenu(activity: Activity, menu: android.view.Menu): Boolean {
        activity.menuInflater.inflate(R.menu.top_menu, menu)
        return true
    }

    /**
     * Handles a top-bar tap. Help opens the Contents / Feedback popup
     * below the toolbar icon; Settings opens the settings screen.
     * When [aboutThisPage] is given, the popup also offers an
     * "About this page" entry (Round 1 fixes, round 17) that shows
     * the current screen's intro text — the welcome message on the
     * dashboard and the chooser, the Stats About on Stats, and a
     * short playlists blurb on Playlists. Returns false for anything
     * it does not own.
     */
    fun onOptionsItemSelected(
        activity: Activity,
        toolbar: View,
        item: android.view.MenuItem,
        aboutThisPage: (() -> Unit)? = null,
    ): Boolean {
        when (item.itemId) {
            R.id.settings -> {
                activity.startActivity(Intent(activity, PrefsActivity::class.java))
                return true
            }
            R.id.help_menu -> {
                val anchor = toolbar.findViewById<View>(R.id.help_menu) ?: toolbar
                androidx.appcompat.widget.PopupMenu(activity, anchor).apply {
                    setForceShowIcon(true)
                    menuInflater.inflate(R.menu.popup_help, menu)
                    menu.findItem(R.id.about_this_page)?.isVisible = aboutThisPage != null
                    setOnMenuItemClickListener { helpItem ->
                        when (helpItem.itemId) {
                            R.id.contents -> {
                                activity.startActivity(
                                    Intent(activity, HelpActivity::class.java).apply {
                                        putExtra(HelpActivity.TOPIC, "index")
                                    },
                                )
                                true
                            }
                            R.id.about_this_page -> {
                                aboutThisPage?.invoke()
                                true
                            }
                            R.id.feedback -> {
                                Utils.sendFeedbackDialog(activity)
                                true
                            }
                            else -> false
                        }
                    }
                }.show()
                return true
            }
            else -> return false
        }
    }
}
