package io.github.nandomango702.stpuzzlerelay

import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.preference.PreferenceManager
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type.displayCutout
import androidx.core.view.WindowInsetsCompat.Type.ime
import androidx.core.view.WindowInsetsCompat.Type.systemBars
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.google.android.material.tabs.TabLayout
import io.github.nandomango702.stpuzzlerelay.NightModeHelper.ActivityWithNightMode
import io.github.nandomango702.stpuzzlerelay.TabBar
import io.github.nandomango702.stpuzzlerelay.backend.BackendName
import io.github.nandomango702.stpuzzlerelay.backend.GameEngineImpl
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.DAILY_COMPLETE_PREFIX
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.HOME_DASHBOARD_KEY
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.SHOW_COMPLETION_BADGES_KEY
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.STATE_PREFS_NAME
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.SOLVE_COUNT_PREFIX
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.TOTAL_TIME_PREFIX
import io.github.nandomango702.stpuzzlerelay.daily.DailyPuzzle
import io.github.nandomango702.stpuzzlerelay.daily.DailyPuzzle.Mode
import io.github.nandomango702.stpuzzlerelay.daily.DailyPuzzle.ModeState
import io.github.nandomango702.stpuzzlerelay.databinding.ActivityStatsBinding
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Stats, in two tabs. Daily: the current month as a calendar where each
 * cell's left half is Easy and right half is Hard (check = solved, arrow
 * = in progress, empty = not started, gold border = both solved), plus a
 * detail panel for the selected day with both modes' status and Play
 * buttons for today and for any in-progress day. Per puzzle: one puzzle's
 * presets, each with its best time or "Not completed".
 *
 * V1 simplification: cells always show both halves. A day whose puzzle has
 * a single preset (no Hard) shows an empty right half; the detail panel,
 * which does know the mode split, shows only the Easy row there.
 */
class StatsActivity : ActivityWithNightMode() {
    private lateinit var binding: ActivityStatsBinding
    private var shownYear = 0
    private var shownMonth = 0 // 0-based
    private var selectedDate: String? = null // "YYYY-MM-DD"
    private lateinit var selectedPuzzle: BackendName
    private var showingPerPuzzle = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Needs a Context (the frozen daily rotation lives in prefs), so
        // this can't be a property initializer any more.
        selectedPuzzle = DailyPuzzle.backendForDate(this, DailyPuzzle.todayString())
        binding = ActivityStatsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // Same top bar as the dashboard and the chooser: the app name,
        // no per-page title and no Up arrow. The bottom tab bar already
        // marks Stats selected, so TalkBack still announces it.
        binding.toolbar.title = getString(R.string.app_name)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            setDisplayShowTitleEnabled(true)
            // Logo in the top left (Round 1 fixes, round 14): the
            // locked Puzzlery mark, same on every home screen. Set
            // in code as well as in the layout's app:logo — the
            // ActionBar display flag is what guarantees it shows.
            setLogo(R.drawable.ic_puzzlery_logo)
            setDisplayUseLogoEnabled(true)
        }
        // Edge-to-edge (Round 1 fixes, round 17): the top bar is NOT
        // lifted by a root listener any more — that swallowed the top
        // inset before the AppBarLayout ever saw it, so the band
        // stopped below the status bar and the strip behind it showed
        // the window background (the light grey in Fernando's Nov 30
        // screenshot). The AppBarLayout's fitsSystemWindows owns the
        // top now, same as the dashboard, chooser and playlists: it
        // pads itself by the status-bar height and paints the band
        // across it. This listener only owns the bottom bar (extend
        // behind the nav bar, grow by the inset) and the toolbar's
        // sides — fitsSystemWindows never handles those, so in
        // landscape the title would slide under a side nav bar.
        // The scrolling content gets its own side listener below.
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomBar.root) { v, windowInsets ->
            val insets = selfHandledInsets(windowInsets)
            if (TabBar.isWideShell(resources)) {
                // Wide shell: the bar is the sidebar — full pane
                // height, never grown; its own edge's inset as its
                // padding, bottom inset for the last tab. The toolbar
                // sits in the pane: opposite edge only.
                val rightSide = TabBar.sidebarOnRight(this)
                v.updatePadding(
                    left = if (rightSide) 0 else insets.left,
                    top = insets.top,
                    right = if (rightSide) insets.right else 0,
                    bottom = insets.bottom,
                )
                binding.toolbar.updatePadding(
                    left = if (rightSide) insets.left else 0,
                    right = if (rightSide) 0 else insets.right,
                )
            } else {
                v.updatePadding(left = insets.left, right = insets.right, bottom = insets.bottom)
                v.updateLayoutParams { height = bottomBarHeightPx() + insets.bottom }
                binding.toolbar.updatePadding(left = insets.left, right = insets.right)
            }
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.statsScrollView) { v, windowInsets ->
            val sides = if (Build.VERSION.SDK_INT >= 35)
                windowInsets.getInsets(systemBars() or displayCutout() or ime())
            else androidx.core.graphics.Insets.NONE
            // Wide shell: the scroll view starts at the pane's edge
            // on the sidebar side — the sidebar owns that inset.
            val wide = TabBar.isWideShell(resources)
            val rightSide = wide && TabBar.sidebarOnRight(this)
            v.updatePadding(
                left = if (wide && !rightSide) 0 else sides.left,
                right = if (rightSide) 0 else sides.right,
            )
            WindowInsetsCompat.CONSUMED
        }
        // Tab bar stays put (Round 1 fixes, round 9): Back here
        // reveals a tabbed screen underneath — kill the default slide
        // so the bar doesn't ride along.
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    finish()
                    overridePendingTransition(0, 0)
                }
            },
        )
        // Home tab bar (Round 1 fixes, round 12): same bar as the
        // dashboard and the chooser. The root inset listener above
        // already lifts the whole screen — bar included — above the
        // navigation bar, so the bar needs no listener of its own.
        TabBar.applySidebarSide(this, binding.bottomBar.root)
        TabBar.bind(
            this, binding.bottomBar, TabBar.Tab.STATS,
            PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean(HOME_DASHBOARD_KEY, true),
        )

        refreshHeader()
        val today = Calendar.getInstance()
        shownYear = today.get(Calendar.YEAR)
        shownMonth = today.get(Calendar.MONTH)
        buildWeekdayHeader()
        binding.statsPrevMonth.setOnClickListener { shiftMonth(-1) }
        binding.statsNextMonth.setOnClickListener { shiftMonth(1) }
        selectedDate = DailyPuzzle.todayString()
        buildMonth()
        showDetail(selectedDate!!)
        setupTabs()
        binding.statsPuzzlePicker?.setOnClickListener { showPuzzlePicker() }
        buildPresetList()
    }

    override fun onResume() {
        super.onResume()
        TabBar.applySidebarSide(this, binding.bottomBar.root)
        // Playing from here may have changed today's states.
        refreshHeader()
        buildMonth()
        selectedDate?.let { showDetail(it) }
        if (showingPerPuzzle) {
            buildPresetList()
            buildPuzzleList()
        }
    }

    // Top bar (Round 1 fixes, round 13): same Settings / Help menu
    // as the dashboard and the chooser, so the title bar is
    // consistent on every home screen.
    override fun onCreateOptionsMenu(menu: Menu): Boolean =
        TopBar.onCreateOptionsMenu(this, menu)

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (TopBar.onOptionsItemSelected(
                this, binding.toolbar, item,
                aboutThisPage = { showStatsAbout() },
            )
        ) return true
        return super.onOptionsItemSelected(item)
    }

    /** Explanation for the stats page: header, calendar legend, and rules. */
    private fun showStatsAbout() {
        AlertDialog.Builder(this)
            .setTitle(R.string.stats_about_title)
            .setMessage(R.string.stats_about_text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun bottomBarHeightPx(): Int {
        val tv = TypedValue()
        return if (theme.resolveAttribute(android.R.attr.actionBarSize, tv, true))
            TypedValue.complexToDimensionPixelSize(tv.data, resources.displayMetrics)
        else (56 * resources.displayMetrics.density).roundToInt()
    }

    /**
     * The system-bar insets this screen handles itself. Gated like the
     * chooser: below API 35 the decor reserves the bar areas itself.
     */
    private fun selfHandledInsets(windowInsets: WindowInsetsCompat): androidx.core.graphics.Insets =
        if (Build.VERSION.SDK_INT >= 35) windowInsets.getInsets(systemBars())
        else androidx.core.graphics.Insets.NONE

    private fun setupTabs() {
        val tabs = binding.statsTabs
        tabs.addTab(tabs.newTab().setText(R.string.stats_tab_daily))
        tabs.addTab(tabs.newTab().setText(R.string.stats_tab_per_puzzle))
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                showingPerPuzzle = tab.position == 1
                binding.statsDailyGroup.visibility =
                    if (showingPerPuzzle) View.GONE else View.VISIBLE
                binding.statsPerPuzzleGroup.visibility =
                    if (showingPerPuzzle) View.VISIBLE else View.GONE
                if (showingPerPuzzle) {
                    buildPresetList()
                    buildPuzzleList()
                }
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
    }

    /**
     * Puzzle picker: the same order as the main menu — the Starred
     * section first, then the rest (each in list order) — from the same
     * starred store, so the Starred section here IS the main menu's.
     * The note under the picker says so.
     */
    private fun showPuzzlePicker() {
        // Completion badges in the picker (Fernando, 2026-11-03):
        // the same badge the main menu shows — same fraction
        // (top-level presets with a legit best over all top-level
        // presets, the engine default standing in for preset-less
        // puzzles), same toggle, same spoken labels.
        val state = getSharedPreferences(STATE_PREFS_NAME, MODE_PRIVATE)
        val showBadges = PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean(SHOW_COMPLETION_BADGES_KEY, true)
        val badges = mutableMapOf<BackendName, Pair<Int, Int>>()
        if (showBadges) {
            for (backend in BackendName.all) {
                try {
                    val paramsList = GameEngineImpl.getPresetsForBackend(backend)
                        .filter { it.params != null }.map { it.params!! }
                        .ifEmpty {
                            listOfNotNull(GameEngineImpl.getDefaultParams(backend))
                        }
                    val solved = paramsList.count {
                        state.getLong(GamePlay.bestTimeKeyFor(backend, it), -1) >= 0
                    }
                    if (paramsList.isNotEmpty() && solved > 0) {
                        badges[backend] = solved to paramsList.size
                    }
                } catch (e: Exception) {
                    // A puzzle whose presets can't be read gets no badge.
                }
            }
        }
        val (starred, others) =
            BackendName.all.partition { GameChooser.isStarred(this, it) }
        val items = mutableListOf<PickerItem>()
        if (starred.isNotEmpty()) {
            items.add(PickerItem.Header(getString(R.string.stats_picker_starred)))
            starred.forEach { items.add(PickerItem.Game(it)) }
        }
        items.add(PickerItem.Header(getString(R.string.stats_picker_others)))
        others.forEach { items.add(PickerItem.Game(it)) }
        val adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun isEnabled(position: Int) = items[position] is PickerItem.Game
            override fun getViewTypeCount() = 2
            override fun getItemViewType(position: Int) =
                if (items[position] is PickerItem.Header) 0 else 1

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                return when (val item = items[position]) {
                    is PickerItem.Header -> TextView(this@StatsActivity).apply {
                        text = item.text
                        textSize = 14f
                        setTypeface(null, Typeface.BOLD)
                        setPadding(dp(16), dp(12), dp(16), dp(4))
                    }
                    is PickerItem.Game -> LinearLayout(this@StatsActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(16), dp(8), dp(16), dp(8))
                        addView(ImageView(this@StatsActivity).apply {
                            setImageDrawable(item.backend.icon(this@StatsActivity))
                            importantForAccessibility =
                                View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            layoutParams =
                                LinearLayout.LayoutParams(dp(32), dp(32))
                        })
                        addView(TextView(this@StatsActivity).apply {
                            text = item.backend.displayName
                            textSize = 16f
                            setPadding(dp(12), 0, 0, 0)
                            layoutParams = LinearLayout.LayoutParams(
                                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
                            )
                        })
                        badges[item.backend]?.let { (solved, total) ->
                            addView(ImageView(this@StatsActivity).apply {
                                setImageDrawable(
                                    ClearedBadgeDrawable(
                                        solved.toFloat() / total,
                                        solved == total,
                                    )
                                )
                                importantForAccessibility =
                                    View.IMPORTANT_FOR_ACCESSIBILITY_NO
                                layoutParams =
                                    LinearLayout.LayoutParams(dp(24), dp(24))
                            })
                            contentDescription = if (solved == total) {
                                getString(
                                    R.string.badge_cleared_label,
                                    item.backend.displayName,
                                )
                            } else {
                                getString(
                                    R.string.badge_progress_label,
                                    item.backend.displayName, solved, total,
                                )
                            }
                        }
                    }
                }
            }
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.stats_picker_title)
            .setAdapter(adapter) { _, which ->
                val item = items[which]
                if (item is PickerItem.Game) {
                    selectedPuzzle = item.backend
                    buildPresetList()
                }
            }
            .show()
    }

    private sealed interface PickerItem {
        data class Header(val text: String) : PickerItem
        data class Game(val backend: BackendName) : PickerItem
    }

    /**
     * Wide shell (web parity, 2026-12-01): the Per-puzzle master
     * list — every game in the picker's order (Starred first, then
     * the rest), the selected one highlighted; tapping a row selects
     * that puzzle for the detail pane beside it. The list exists
     * only in the wide layout; portrait keeps the picker button.
     */
    private fun buildPuzzleList() {
        val list = binding.statsPuzzleList ?: return
        list.removeAllViews()
        val (starred, others) =
            BackendName.all.partition { GameChooser.isStarred(this, it) }
        for (backend in starred + others) {
            val selected = backend == selectedPuzzle
            val name = TextView(this).apply {
                text = backend.displayName
                textSize = 16f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = dp(8) }
                if (selected) {
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                isSelected = selected
                if (selected) {
                    val tv = android.util.TypedValue()
                    if (theme.resolveAttribute(
                            R.attr.chooserSectionBackground, tv, true
                        )
                    ) {
                        if (tv.resourceId != 0) setBackgroundResource(tv.resourceId)
                        else setBackgroundColor(tv.data)
                    }
                }
                contentDescription = backend.displayName
                isFocusable = true
                isClickable = true
                addView(ImageView(this@StatsActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                    setImageDrawable(backend.icon(this@StatsActivity))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                addView(name)
                setOnClickListener {
                    selectedPuzzle = backend
                    buildPresetList()
                    buildPuzzleList()
                }
            }
            list.addView(row)
        }
    }

    /**
     * Per-puzzle tab: the selected puzzle's presets, each with its best
     * time or "Not completed". Completed = a legit best exists (daily
     * solves record one too; Show-solution and restarted runs never do).
     * Presets come from the same bridge as the daily picker; puzzles with
     * no top-level presets get a single Default row. Tapping a row
     * launches that preset as a fresh ordinary game.
     *
     * The main section lists the TOP-LEVEL presets, and every figure
     * in the summary card below (average best, presets cleared) is
     * computed over them alone — the settled split: completion math
     * stays top-level forever. Presets nested under submenus (Loopy's
     * "More..." set) render underneath in their own Bonus section
     * with its own solved count: they show bests and can be starred
     * like any other row, but never count toward a completion figure.
     * Long-pressing a row stars/unstars that preset (favorite presets,
     * v0.7.0); TalkBack gets the same toggle as a named action on the
     * row, and a favorited row shows a star and says so. A solved
     * preset (a legit best exists) says so in the row's description
     * but shows no solved glyph — the best time on the row, or
     * "Not completed", already says it visually (Fernando's call,
     * Round 2 fix). The in-game type menu keeps its ★/✓ prefixes.
     */
    private fun buildPresetList() {
        val list = binding.statsPresetList
        list.removeAllViews()
        binding.statsPuzzlePicker?.text =
            getString(R.string.stats_puzzle_picker_label, selectedPuzzle.displayName)
        val state = getSharedPreferences(STATE_PREFS_NAME, MODE_PRIVATE)
        val solves = state.getLong(SOLVE_COUNT_PREFIX + selectedPuzzle, 0)
        val totalTime = state.getLong(TOTAL_TIME_PREFIX + selectedPuzzle, 0)
        var bestMillis: List<Long> = emptyList()
        var bonusRows: List<Triple<String, String?, String?>> = emptyList()
        val rows: List<Triple<String, String?, String?>> = try {
            val (topLevel, nested) = PresetTree.partition(
                GameEngineImpl.getPresetsForBackend(selectedPuzzle).toList()
            )
            // The Bonus section's rows ride along, but nothing below
            // counts them: bestMillis and the summary card's figures
            // are computed from the main (top-level) rows only.
            bonusRows = nested.map {
                Triple(it.title, it.params, bestFor(state, it.params!!))
            }
            if (topLevel.isEmpty()) {
                val defaultParams = GameEngineImpl.getDefaultParams(selectedPuzzle)
                bestMillis = listOfNotNull(defaultParams?.let { bestMillisFor(state, it) })
                listOf(
                    Triple(
                        getString(R.string.stats_preset_default),
                        defaultParams,
                        defaultParams?.let { bestFor(state, it) }
                    )
                )
            } else {
                bestMillis = topLevel.mapNotNull { bestMillisFor(state, it.params!!) }
                topLevel.map { Triple(it.title, it.params, bestFor(state, it.params!!)) }
            }
        } catch (e: Exception) {
            list.addView(TextView(this).apply {
                text = getString(R.string.stats_presets_unavailable)
                textSize = 16f
            })
            return
        }
        for ((title, params, best) in rows) list.addView(presetRow(title, params, best))
        if (bonusRows.isNotEmpty()) {
            list.addView(
                bonusHeader(
                    solved = bonusRows.count { it.third != null },
                    total = bonusRows.size,
                )
            )
            for ((title, params, best) in bonusRows) {
                list.addView(presetRow(title, params, best))
            }
        }
        // TalkBack support tag: what Describe board can do for this
        // puzzle, once its level has been verified on-device.
        TalkBackSupport.phrase(this, selectedPuzzle)?.let { phrase ->
            list.addView(TextView(this).apply {
                text = getString(R.string.stats_tb_support, phrase)
                textSize = 14f
                alpha = 0.7f
                setPadding(0, dp(16), 0, 0)
            })
        }
        val avgBest = if (bestMillis.isNotEmpty()) {
            DailyPuzzle.formatTime(bestMillis.average().toLong())
        } else {
            "—"
        }
        list.addView(
            summaryCard(
                avgBest = avgBest,
                solves = solves,
                cleared = rows.count { it.third != null },
                total = rows.size,
                timeSpent = formatTotalTime(totalTime)
            )
        )
    }

    /**
     * Compact total time for the per-puzzle header: seconds under a
     * minute, whole minutes under an hour, hours + minutes above that
     * ("42m", "2h 15m").
     */
    private fun formatTotalTime(millis: Long): String {
        val seconds = millis / 1000
        if (seconds < 60) return "${seconds}s"
        val minutes = seconds / 60
        if (minutes < 60) return "${minutes}m"
        return "${minutes / 60}h ${minutes % 60}m"
    }

    private fun bestFor(state: SharedPreferences, params: String): String? {
        val key = GamePlay.bestTimeKeyFor(selectedPuzzle, params)
        val best = state.getLong(key, -1)
        return if (best >= 0) DailyPuzzle.formatTime(best) else null
    }

    private fun bestMillisFor(state: SharedPreferences, params: String): Long? {
        val best = state.getLong(GamePlay.bestTimeKeyFor(selectedPuzzle, params), -1)
        return if (best >= 0) best else null
    }

    /** Resolves a theme attribute (e.g. the shared card surface) to a colour. */
    private fun themeColor(attr: Int): Int {
        val tv = TypedValue()
        theme.resolveAttribute(attr, tv, true)
        return tv.data
    }

    /**
     * Summary card under the preset list: a 2x2 grid with the two time
     * stats on the top row (average best time across the cleared presets,
     * total time spent) and the two count stats below (total legit solves,
     * preset coverage). All of the per-puzzle numbers live here; the tab
     * shows none of them above the list.
     */
    private fun summaryCard(
        avgBest: String,
        solves: Long,
        cleared: Int,
        total: Int,
        timeSpent: String
    ): View {
        val pct = if (total > 0) cleared * 100 / total else 0
        val cells = listOf(
            getString(R.string.stats_summary_avg_best) to avgBest,
            getString(R.string.stats_summary_time) to timeSpent,
            getString(R.string.stats_summary_solves) to solves.toString(),
            getString(R.string.stats_summary_cleared) to
                getString(R.string.stats_summary_cleared_value, cleared, total, pct)
        )
        fun cell(label: String, value: String): View {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
                addView(TextView(this@StatsActivity).apply {
                    text = label
                    textSize = 12f
                    alpha = 0.7f
                })
                addView(TextView(this@StatsActivity).apply {
                    text = value
                    textSize = 18f
                    setTypeface(null, Typeface.BOLD)
                })
            }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(themeColor(R.attr.chooserSectionBackground))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
            addView(TextView(this@StatsActivity).apply {
                text = getString(R.string.stats_summary_title)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, 0, 0, dp(8))
            })
            for (row in 0 until 2) {
                addView(LinearLayout(this@StatsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    if (row == 1) setPadding(0, dp(8), 0, 0)
                    addView(cell(cells[row * 2].first, cells[row * 2].second))
                    addView(cell(cells[row * 2 + 1].first, cells[row * 2 + 1].second))
                })
            }
        }
    }

    /**
     * The Bonus section's header: a bold "Bonus presets" title over
     * its own solved count ("Bonus: X of Y solved"). The title is a
     * real accessibility heading, so TalkBack's heading navigation
     * finds the section, and the count is a plain text row right
     * under it — the same treatment as the TalkBack support line at
     * the foot of this list.
     */
    private fun bonusHeader(solved: Int, total: Int): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, 0)
            addView(TextView(this@StatsActivity).apply {
                text = getString(R.string.stats_bonus_presets_header)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                ViewCompat.setAccessibilityHeading(this, true)
            })
            addView(TextView(this@StatsActivity).apply {
                text = getString(R.string.stats_bonus_count, solved, total)
                textSize = 14f
                alpha = 0.7f
            })
        }
    }

    /**
     * Stars or unstars [params] of the selected puzzle. The flag is a
     * Boolean under [GamePlay.favoriteKeyFor] in the state store —
     * the same store and the same preset identity as the preset's
     * best time — and un-starring removes the key, so absence always
     * means "not a favorite". Rebuilds the list so the star, the
     * spoken state and the toggle's action label all update at once,
     * and announces the change for TalkBack users.
     */
    private fun toggleFavoritePreset(params: String, title: String) {
        val state = getSharedPreferences(STATE_PREFS_NAME, MODE_PRIVATE)
        val key = GamePlay.favoriteKeyFor(selectedPuzzle, params)
        val nowFavorite = !state.getBoolean(key, false)
        state.edit {
            if (nowFavorite) putBoolean(key, true) else remove(key)
        }
        buildPresetList()
        binding.statsPresetList.announceForAccessibility(
            getString(
                if (nowFavorite) R.string.preset_now_starred
                else R.string.preset_now_unstarred,
                title,
            )
        )
    }

    private fun presetRow(title: String, params: String?, best: String?): View {
        // Favorite state comes from the same state store and keying
        // as the row's best time, so the star and the best can never
        // disagree about which preset this row is.
        val favorite = params != null && getSharedPreferences(
            STATE_PREFS_NAME, MODE_PRIVATE
        ).getBoolean(GamePlay.favoriteKeyFor(selectedPuzzle, params), false)
        // Solved = a legit best time is recorded for this preset —
        // the same fact the row's best text shows, and the standard
        // Stats, the badges and the unsolved pools all use.
        val solved = best != null
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            if (favorite) {
                addView(ImageView(this@StatsActivity).apply {
                    setImageResource(R.drawable.ic_star)
                    // The row's content description carries the state.
                    importantForAccessibility =
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                        marginEnd = dp(8)
                    }
                })
            }
            addView(TextView(this@StatsActivity).apply {
                text = title
                textSize = 16f
                // Keep a gap before the status text: a long title (e.g.
                // "6x6 Penrose (kite/dart) - Hard") otherwise fills its
                // weighted slot edge to edge and runs straight into
                // "Not completed".
                setPadding(0, 0, dp(12), 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
            })
            addView(TextView(this@StatsActivity).apply {
                text = best ?: getString(R.string.stats_preset_not_completed)
                textSize = 16f
                if (best == null) alpha = 0.6f
            })
            if (params != null) {
                val presetParams = params
                isClickable = true
                isFocusable = true
                val tv = TypedValue()
                if (theme.resolveAttribute(
                        android.R.attr.selectableItemBackground, tv, true
                    )
                ) {
                    setBackgroundResource(tv.resourceId)
                }
                contentDescription =
                    getString(R.string.stats_preset_play, selectedPuzzle.displayName, title) +
                        (if (favorite) {
                            getString(R.string.stats_preset_favorite_suffix)
                        } else {
                            ""
                        }) +
                        (if (solved) {
                            getString(R.string.stats_preset_solved_suffix)
                        } else {
                            ""
                        })
                setOnClickListener { launchPreset(presetParams) }
                setOnLongClickListener {
                    toggleFavoritePreset(presetParams, title)
                    true
                }
                // TalkBack: the star toggle as a named action on the
                // row, so it is reachable and labelled without a
                // long-press — flipping the same flag the long-press
                // flips, with the row's description carrying the state.
                ViewCompat.setAccessibilityDelegate(
                    this,
                    object : AccessibilityDelegateCompat() {
                        override fun onInitializeAccessibilityNodeInfo(
                            host: View,
                            info: AccessibilityNodeInfoCompat,
                        ) {
                            super.onInitializeAccessibilityNodeInfo(host, info)
                            info.addAction(
                                AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                                    TOGGLE_FAVORITE_ACTION_ID,
                                    getString(
                                        if (favorite) R.string.unstar_preset
                                        else R.string.star_preset
                                    ),
                                )
                            )
                        }

                        override fun performAccessibilityAction(
                            host: View,
                            action: Int,
                            args: Bundle?,
                        ): Boolean {
                            if (action == TOGGLE_FAVORITE_ACTION_ID) {
                                toggleFavoritePreset(presetParams, title)
                                return true
                            }
                            return super.performAccessibilityAction(host, action, args)
                        }
                    },
                )
                addView(TextView(this@StatsActivity).apply {
                    text = "›"
                    textSize = 16f
                    alpha = 0.5f
                    setPadding(dp(8), 0, 0, 0)
                })
            }
        }
    }

    /**
     * Launches [params] of the selected puzzle as a fresh ordinary game —
     * the same params-URI path as the chooser's random picker, so a solve
     * from here records bests and counters exactly like any other game.
     */
    private fun launchPreset(params: String) {
        startActivity(Intent(this, GamePlay::class.java).apply {
            data = Uri.fromParts(GamePlay.OUR_SCHEME, "$selectedPuzzle:$params", null)
            putExtra(GamePlay.EXTRA_ORIGIN, GamePlay.ORIGIN_STATS)
        })
    }

    private fun refreshHeader() {
        binding.statsEasySummary.text = getString(
            R.string.stats_mode_summary,
            getString(R.string.daily_easy),
            DailyPuzzle.streak(this, Mode.EASY),
            DailyPuzzle.longestStreak(this, Mode.EASY),
            DailyPuzzle.totalSolved(this, Mode.EASY)
        )
        binding.statsHardSummary.text = getString(
            R.string.stats_mode_summary,
            getString(R.string.daily_hard),
            DailyPuzzle.streak(this, Mode.HARD),
            DailyPuzzle.longestStreak(this, Mode.HARD),
            DailyPuzzle.totalSolved(this, Mode.HARD)
        )
    }

    private fun buildWeekdayHeader() {
        val symbols = DateFormatSymbols.getInstance().shortWeekdays // 1..7, [0] empty
        val first = Calendar.getInstance().firstDayOfWeek
        val header = binding.statsWeekdayHeader
        header.removeAllViews()
        for (i in 0 until 7) {
            val dow = (first - 1 + i) % 7 + 1
            header.addView(TextView(this).apply {
                text = symbols[dow]
                gravity = Gravity.CENTER
                setTypeface(null, Typeface.BOLD)
                layoutParams = equalColumnParams()
            })
        }
    }

    private fun buildMonth() {
        val cal = Calendar.getInstance()
        cal.set(shownYear, shownMonth, 1)
        val offset = (cal.get(Calendar.DAY_OF_WEEK) - cal.firstDayOfWeek + 7) % 7
        val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        binding.statsMonthTitle.text =
            SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(cal.time)
        // Announce the new month to TalkBack when paging with the
        // arrows (focus stays on the arrow, so without a live region
        // the change is silent).
        binding.statsMonthTitle.accessibilityLiveRegion =
            View.ACCESSIBILITY_LIVE_REGION_POLITE
        val grid = binding.statsGrid
        grid.removeAllViews()
        repeat(offset) { grid.addView(Space(this).apply { layoutParams = equalColumnParams() }) }
        for (day in 1..daysInMonth) {
            // Locale.ROOT: must match DailyPuzzle's ASCII storage keys.
            val dateStr = String.format(Locale.ROOT, "%04d-%02d-%02d", shownYear, shownMonth + 1, day)
            grid.addView(dayCell(dateStr, day))
        }
        val trailing = (7 - (offset + daysInMonth) % 7) % 7
        repeat(trailing) { grid.addView(Space(this).apply { layoutParams = equalColumnParams() }) }
        updateMonthNav()
    }

    /** Pages the calendar one month back or forward, then re-renders. */
    private fun shiftMonth(delta: Int) {
        val cal = Calendar.getInstance()
        cal.set(shownYear, shownMonth, 1)
        cal.add(Calendar.MONTH, delta)
        shownYear = cal.get(Calendar.YEAR)
        shownMonth = cal.get(Calendar.MONTH)
        // The detail pane describes a day in the month just left;
        // drop it rather than leave a stale day under the new month.
        selectedDate = null
        binding.statsDetailGroup.visibility = View.GONE
        buildMonth()
    }

    /**
     * Month paging bounds: never into the future; backwards at most
     * to the earlier of the oldest daily record's month or twelve
     * months ago, so there is always somewhere to page to. Past
     * months are view-only in practice: their attempt boards were
     * cleaned up monthly, so no day in them can offer a resume.
     */
    private fun updateMonthNav() {
        val now = Calendar.getInstance()
        val curYear = now.get(Calendar.YEAR)
        val curMonth = now.get(Calendar.MONTH)
        binding.statsNextMonth.isEnabled =
            shownYear < curYear || (shownYear == curYear && shownMonth < curMonth)
        val floor = earliestPageableMonth()
        binding.statsPrevMonth.isEnabled =
            shownYear > floor.first || (shownYear == floor.first && shownMonth > floor.second)
    }

    /** (year, month) of the oldest month the calendar may page back to. */
    private fun earliestPageableMonth(): Pair<Int, Int> {
        var earliest: String? = null
        for (key in PreferenceManager.getDefaultSharedPreferences(this).all.keys) {
            if (!key.startsWith(DAILY_COMPLETE_PREFIX)) continue
            val date = key.takeLast(10)
            // Full shape check before the toInt() calls below: a
            // planted key (e.g. from a doctored backup) whose date
            // fields are not digits must be skipped, not crash.
            val wellFormed = date.length == 10 && date[4] == '-' && date[7] == '-' &&
                date.substring(0, 4).all { it.isDigit() } &&
                date.substring(5, 7).all { it.isDigit() } &&
                date.substring(8, 10).all { it.isDigit() }
            if (!wellFormed) continue
            val current = earliest
            if (current == null || date < current) {
                earliest = date
            }
        }
        val cal = Calendar.getInstance()
        cal.add(Calendar.MONTH, -12)
        var floorYear = cal.get(Calendar.YEAR)
        var floorMonth = cal.get(Calendar.MONTH)
        if (earliest != null) {
            val y = earliest.substring(0, 4).toInt()
            val m = earliest.substring(5, 7).toInt() - 1
            if (y < floorYear || (y == floorYear && m < floorMonth)) {
                floorYear = y
                floorMonth = m
            }
        }
        return floorYear to floorMonth
    }

    private fun dayCell(dateStr: String, day: Int): View {
        val easy = DailyPuzzle.dayModeState(this, dateStr, Mode.EASY)
        val hard = DailyPuzzle.dayModeState(this, dateStr, Mode.HARD)
        val today = DailyPuzzle.todayString()
        val isToday = dateStr == today
        val isFuture = dateStr > today // ISO dates compare lexicographically
        val isSelected = dateStr == selectedDate
        val isPerfect = easy.state == ModeState.SOLVED && hard.state == ModeState.SOLVED
        val touched = easy.state != ModeState.NOT_STARTED ||
            hard.state != ModeState.NOT_STARTED
        val night = isNight()
        // Wide shell: the calendar gets bigger cells and numbers
        // (Fernando's landscape pass, 2026-12-01).
        val wide = TabBar.isWideShell(resources)
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(if (wide) 7 else 4), dp(4), dp(if (wide) 7 else 4))
            background = cellBackground(isPerfect, touched, isSelected, night)
            isClickable = true
            isFocusable = true
        }
        val number = TextView(this).apply {
            text = day.toString()
            textSize = if (wide) 19f else 16f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                dp(if (wide) 36 else 28), dp(if (wide) 36 else 28),
            )
            // Today is a cyan ring on the number. Selected is a border on
            // the tile itself (see cellBackground), never a circle behind
            // the number, so the two can never collide with the number or
            // the status marks.
            background = if (isToday) ringBackground(if (night) TODAY_RING else TODAY_RING_DAY) else null
            // Night: numbers are always white — tiles are dark and the
            // page background is dark, so nothing ever inverts to black.
            // Day: dark numbers on the light tiles, default elsewhere.
            if (night) {
                setTextColor(Color.WHITE)
            } else if (touched) {
                // The number sits on the light tile: dark text, or it
                // washes out (light text on a light tile).
                setTextColor(DARK_TEXT)
            }
            if (isToday) setTypeface(null, Typeface.BOLD)
            if (!isToday && (isFuture || !touched)) {
                alpha = 0.4f
            }
        }
        val marks = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        marks.addView(markView(easy.state))
        marks.addView(markView(hard.state))
        cell.addView(number)
        cell.addView(marks)
        cell.contentDescription = describeDay(dateStr, easy, hard, isToday, isFuture)
        cell.setOnClickListener {
            selectedDate = dateStr
            buildMonth()
            showDetail(dateStr)
        }
        cell.layoutParams = equalColumnParams()
        return cell
    }

    private fun markView(state: ModeState): TextView {
        // Fixed width keeps the left = Easy / right = Hard positions stable
        // even when one half is empty.
        return TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            includeFontPadding = false
            // Fixed height for both marks: the ✓ and ▶ glyphs have different
            // font metrics, so wrap-content heights put their centres on
            // different lines. Identical boxes share one centre line.
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(18))
            when (state) {
                ModeState.SOLVED -> {
                    text = "✓"
                    setTextColor(if (isNight()) CHECK_GREEN else CHECK_GREEN_DAY)
                }
                ModeState.IN_PROGRESS -> {
                    text = "▶"
                    setTextColor(ARROW_AMBER)
                }
                ModeState.NOT_STARTED -> text = ""
            }
        }
    }

    private fun describeDay(
        dateStr: String,
        easy: DailyPuzzle.DayModeState,
        hard: DailyPuzzle.DayModeState,
        isToday: Boolean,
        isFuture: Boolean
    ): String {
        val date = formatDateLong(dateStr)
        if (isFuture) return "$date, not yet available"
        val parts = StringBuilder(date)
        if (isToday) parts.append(", today")
        parts.append(", ${getString(R.string.daily_easy)} ${stateText(easy)}")
        parts.append(", ${getString(R.string.daily_hard)} ${stateText(hard)}")
        return parts.toString()
    }

    private fun stateText(state: DailyPuzzle.DayModeState): String {
        return when (state.state) {
            ModeState.SOLVED -> getString(
                R.string.stats_solved_in,
                DailyPuzzle.formatTime(state.solveMillis ?: 0L)
            )
            ModeState.IN_PROGRESS ->
                // Web parity (2026-12-01): the bare elapsed time,
                // like the dashboard; "In progress" only when the
                // attempt has no saved timer (a purged board's
                // attempted-day marker).
                state.attemptMillis?.let { timeInText(it) }
                    ?: getString(R.string.stats_in_progress)
            ModeState.NOT_STARTED -> getString(R.string.stats_not_started)
        }
    }

    /** Elapsed time as "N min in" — or "N s in" under a minute.
     * The dashboard's wording (its timeInText), mirrored here. */
    private fun timeInText(timerMs: Long): String? = when {
        timerMs < 0 -> null
        timerMs / 60000 >= 1 -> getString(R.string.dashboard_time_in, (timerMs / 60000).toInt())
        else -> getString(R.string.dashboard_time_in_seconds, (timerMs / 1000).toInt())
    }

    private fun showDetail(dateStr: String) {
        val backend = DailyPuzzle.backendForDate(this, dateStr)
        val isToday = dateStr == DailyPuzzle.todayString()
        // Wide shell (web parity, 2026-12-01): the detail header
        // names the day number ("Daily #33") and shows the puzzle's
        // icon, and each mode gains its streak line — the web
        // version's detail card. Portrait keeps the plainer header.
        val wide = TabBar.isWideShell(resources)
        binding.statsDetailDate.text = formatDateLong(dateStr) +
            if (wide) {
                " · " + getString(R.string.stats_daily_number, dailyNumber(dateStr))
            } else {
                ""
            }
        binding.statsDetailPuzzle.text = backend.displayName
        binding.statsDetailIcon?.setImageDrawable(backend.icon(this))
        val modes = DailyPuzzle.modesFor(backend)
        // Round 27: the detail names each mode's preset (the same
        // cards the dashboard shows), and the solved state gets its
        // own line under it instead of trailing the mode label.
        val cards = try {
            GameLauncher.dailyModeCards(this, backend)
        } catch (e: Exception) {
            emptyList()
        }
        val easyState = DailyPuzzle.dayModeState(this, dateStr, Mode.EASY)
        val easyPreset = cards.firstOrNull { it.mode == Mode.EASY }?.presetTitle
        binding.statsDetailEasy.text =
            listOfNotNull(getString(R.string.daily_easy), easyPreset)
                .joinToString(" · ") +
                (if (wide) "\n" + detailStreakLine(Mode.EASY) else "") +
                "\n" + stateText(easyState)
        val hardParams = modes.find { it.first == Mode.HARD }?.second
        if (hardParams != null) {
            val hardState = DailyPuzzle.dayModeState(this, dateStr, Mode.HARD)
            val hardPreset = cards.firstOrNull { it.mode == Mode.HARD }?.presetTitle
            binding.statsDetailHard.text =
                listOfNotNull(getString(R.string.daily_hard), hardPreset)
                    .joinToString(" · ") +
                    (if (wide) "\n" + detailStreakLine(Mode.HARD) else "") +
                    "\n" + stateText(hardState)
            binding.statsDetailHard.visibility = View.VISIBLE
            // Round 25: the Hard column and its divider follow the
            // text — a single-mode day leaves Easy the full width.
            binding.statsHardColumn.visibility = View.VISIBLE
            binding.statsDetailDivider.visibility = View.VISIBLE
        } else {
            binding.statsDetailHard.visibility = View.GONE
            binding.statsHardColumn.visibility = View.GONE
            binding.statsDetailDivider.visibility = View.GONE
        }
        // Play buttons: today always, plus any in-progress day in
        // the CURRENT month (a past attempt within this month
        // resumes its board; without a board it generates that
        // date's puzzle fresh). Solved / untouched past days stay
        // view-only. The month condition is structural, not just a
        // comment: past months are view-only even if an old attempt
        // record somehow exists (e.g. carried in by a backup
        // import) — the monthly purge is the cleaner, not the guard.
        val inCurrentMonth =
            dateStr.substring(0, 7) == DailyPuzzle.todayString().substring(0, 7)
        if (isToday || (inCurrentMonth && easyState.state == ModeState.IN_PROGRESS)) {
            binding.statsEasyPlay.visibility = View.VISIBLE
            binding.statsEasyPlay.text = playLabel(easyState)
            val easyParams = modes.find { it.first == Mode.EASY }?.second
            binding.statsEasyPlay.setOnClickListener {
                launchDaily(dateStr, Mode.EASY, easyParams)
            }
            // Practice rides with Play (web parity, 2026-12-01):
            // the same board as an ordinary game, never an attempt.
            binding.statsEasyPractice.visibility = View.VISIBLE
            binding.statsEasyPractice.setOnClickListener {
                easyParams?.let { GameLauncher.launchPractice(this, backend, it) }
            }
        } else {
            binding.statsEasyPlay.visibility = View.GONE
            binding.statsEasyPractice.visibility = View.GONE
        }
        if (hardParams != null) {
            val hardState = DailyPuzzle.dayModeState(this, dateStr, Mode.HARD)
            if (isToday || (inCurrentMonth && hardState.state == ModeState.IN_PROGRESS)) {
                binding.statsHardPlay.visibility = View.VISIBLE
                binding.statsHardPlay.text = playLabel(hardState)
                binding.statsHardPlay.setOnClickListener {
                    launchDaily(dateStr, Mode.HARD, hardParams)
                }
                binding.statsHardPractice.visibility = View.VISIBLE
                binding.statsHardPractice.setOnClickListener {
                    GameLauncher.launchPractice(this, backend, hardParams)
                }
            } else {
                binding.statsHardPlay.visibility = View.GONE
                binding.statsHardPractice.visibility = View.GONE
            }
        } else {
            binding.statsHardPlay.visibility = View.GONE
            binding.statsHardPractice.visibility = View.GONE
        }
        binding.statsDetailGroup.visibility = View.VISIBLE
    }

    private fun playLabel(state: DailyPuzzle.DayModeState): String {
        return when (state.state) {
            ModeState.SOLVED -> getString(R.string.play_again)
            ModeState.IN_PROGRESS -> getString(R.string.daily_continue_attempt)
            ModeState.NOT_STARTED -> getString(R.string.daily_attempt)
        }
    }

    private fun launchDaily(dateStr: String, mode: Mode, params: String?) {
        val backend = DailyPuzzle.backendForDate(this, dateStr)
        startActivity(Intent(this, GamePlay::class.java).apply {
            data = Uri.fromParts(GamePlay.OUR_SCHEME, backend.toString(), null)
            putExtra(GamePlay.EXTRA_DAILY_DATE, dateStr)
            putExtra(GamePlay.EXTRA_DAILY_MODE, mode.name.lowercase())
            putExtra(GamePlay.EXTRA_ORIGIN, GamePlay.ORIGIN_STATS)
            params?.let { putExtra(GamePlay.EXTRA_DAILY_PARAMS, it) }
        })
    }

    /** "Daily #N": days since the first daily (2026-10-30), counting
     * that day as #1 — the numbering the web version's detail shows.
     * Parsed as UTC so daylight-saving shifts can't skew the count. */
    private fun dailyNumber(dateStr: String): Int {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val start = fmt.parse("2026-10-30")?.time ?: return 0
        val day = fmt.parse(dateStr)?.time ?: return 0
        return ((day - start) / 86_400_000L).toInt() + 1
    }

    /** The mode's current streak as one line, for the wide detail
     * card (web parity): "🔥 N day streak · Best M", Best only when
     * it beats the current streak — the dashboard's own rule. */
    private fun detailStreakLine(mode: Mode): String {
        val streak = DailyPuzzle.streak(this, mode)
        val longest = DailyPuzzle.longestStreak(this, mode)
        val base = if (streak > 0) getString(R.string.daily_streak, streak)
        else getString(R.string.daily_no_streak)
        return if (longest > streak) {
            base + " · " + getString(R.string.dashboard_best_streak, longest)
        } else {
            base
        }
    }

    private fun formatDateLong(dateStr: String): String {
        // SimpleDateFormat.parse throws on unparseable input rather than
        // returning null, so fail soft to the raw string.
        val parsed = try {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateStr)
        } catch (_: Exception) {
            null
        }
        return if (parsed != null) {
            SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()).format(parsed)
        } else {
            dateStr
        }
    }

    private fun equalColumnParams(): GridLayout.LayoutParams {
        return GridLayout.LayoutParams().apply {
            width = 0
            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
        }
    }

    /**
     * Cell background: a shaded tile on touched days (untouched days stay
     * flat), a gold border on perfect days, and a border on the selected
     * day. The selected border is the tile's own edge — white at night,
     * near-black by day — never a circle behind the number, so it can't
     * collide with the number or the status marks. The border shares the
     * tile's exact bounds, so selecting a day never resizes its fill; on a
     * selected perfect day it draws over the gold edge.
     */
    private fun cellBackground(
        isPerfect: Boolean,
        touched: Boolean,
        isSelected: Boolean,
        night: Boolean
    ): Drawable {
        val tile = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(4).toFloat()
            setColor(
                if (touched) {
                    ContextCompat.getColor(
                        this@StatsActivity, R.color.stats_touched_background
                    )
                } else {
                    Color.TRANSPARENT
                }
            )
            if (isPerfect) setStroke(dp(2), if (night) GOLD else GOLD_DAY)
        }
        if (!isSelected) return tile
        val border = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(4).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(dp(2), if (night) Color.WHITE else SELECTED_DAY)
        }
        // Same bounds as the tile: the outline traces the fill's own box
        // instead of wrapping it from outside (the old 3dp inset shrank the
        // fill whenever a day was selected).
        return LayerDrawable(arrayOf(tile, border))
    }

    private fun ringBackground(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(2), color)
        }
    }

    private fun isNight(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        /** Accessibility action id for the preset rows' star toggle. */
        private const val TOGGLE_FAVORITE_ACTION_ID = 0x4657 // "FW"
        private val GOLD = Color.parseColor("#FFB300")
        private val GOLD_DAY = Color.parseColor("#D97706")
        private val CHECK_GREEN = Color.parseColor("#4CAF50")
        private val CHECK_GREEN_DAY = Color.parseColor("#16A34A")
        private val ARROW_AMBER = Color.parseColor("#FF9800")
        private val TODAY_RING = Color.parseColor("#06B6D4")
        private val TODAY_RING_DAY = Color.parseColor("#0284C7")
        private val SELECTED_DAY = Color.parseColor("#111827")
        private val DARK_TEXT = Color.parseColor("#212121")
    }
}
