package io.github.nandomango702.stpuzzlerelay

import android.animation.LayoutTransition
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.style.TextAppearanceSpan
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.View.GONE
import android.view.View.VISIBLE
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type.displayCutout
import androidx.core.view.WindowInsetsCompat.Type.ime
import androidx.core.view.WindowInsetsCompat.Type.systemBars
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.gridlayout.widget.GridLayout
import androidx.preference.PreferenceManager
import io.github.nandomango702.stpuzzlerelay.backend.BackendName
import io.github.nandomango702.stpuzzlerelay.backend.BackendName.Companion.byLowerCase
import io.github.nandomango702.stpuzzlerelay.backend.LOOPY
import io.github.nandomango702.stpuzzlerelay.backend.MINES
import io.github.nandomango702.stpuzzlerelay.backend.PATTERN
import io.github.nandomango702.stpuzzlerelay.backend.SOLO
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.CHOOSER_STYLE_KEY
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.HOME_DASHBOARD_KEY
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.SAVED_BACKEND
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.SHOW_COMPLETION_BADGES_KEY
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.STATE_PREFS_NAME
import io.github.nandomango702.stpuzzlerelay.daily.DailyPuzzle
import io.github.nandomango702.stpuzzlerelay.databinding.ChooserBinding
import io.github.nandomango702.stpuzzlerelay.databinding.ListItemBinding
import io.github.nandomango702.stpuzzlerelay.launch.GameGenerator.Companion.executableIsMissing
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

class GameChooser : ActivityWithLoadButton(), OnSharedPreferenceChangeListener {
    private lateinit var binding: ChooserBinding
    private lateinit var prefs: SharedPreferences
    private var useGrid = false
    private var showDescriptions = true
    private var showGridNames = false
    // Original gravities of the shared item layout, captured at build time
    // so switching back out of "Icons with names" restores them exactly.
    private var origHighlightGravity = Gravity.NO_GRAVITY
    private var origTextGravity = Gravity.NO_GRAVITY
    private val itemBindings: MutableMap<BackendName, ListItemBinding> = LinkedHashMap()
    private var menu: Menu? = null
    private var scrollToOnNextLayout: BackendName? = null
    private var resumeTime: Long = 0
    private var wasNight = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.TESTER_BUILD) {
            // Tester builds: there is no chooser — every route
            // "home" (Back from a game, the MAIN intent filter) lands
            // on the brief screen instead. This also keeps the
            // automatic update check below unreachable in that build.
            startActivity(Intent().setClassName(this, BuildConfig.TESTER_BRIEF_CLASS))
            finish()
            return
        }
        if (executableIsMissing(this)) {
            finish()
            return
        }
        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        prefs.registerOnSharedPreferenceChangeListener(this)
        wasNight = NightModeHelper.isNight(resources.configuration)
        val state = getSharedPreferences(STATE_PREFS_NAME, MODE_PRIVATE)
        val oldCS = state.getString(CHOOSER_STYLE_KEY, null)
        if (oldCS != null) {  // migrate to somewhere more sensible
            prefs.edit { putString(CHOOSER_STYLE_KEY, oldCS) }
            state.edit { remove(CHOOSER_STYLE_KEY) }
        }
        val chooserStyle = prefs.getString(CHOOSER_STYLE_KEY, "list")
        useGrid = chooserStyle == "grid" || chooserStyle == "gridnames"
        showDescriptions = chooserStyle == "list"
        showGridNames = chooserStyle == "gridnames"
        // Home dashboard (v0.8.0): when the toggle is on, the dashboard
        // is the app's front door and this screen is just its Games tab.
        // Route MAIN and bare (Up-navigation) launches there. The
        // Games tab and PICK intents stay here.
        val stayHere = intent.getBooleanExtra(TabBar.EXTRA_OPEN_CHOOSER, false)
        if (!stayHere
            && prefs.getBoolean(HOME_DASHBOARD_KEY, true)
            && (intent.action == Intent.ACTION_MAIN || intent.action == null)) {
            startActivity(Intent(this, DashboardActivity::class.java))
            finish()
            return
        }
        // The chooser is the app's front door (and the backup-import
        // relaunch target): purge stale daily attempt boards here,
        // so an old month's
        // attempts can never linger resumable — e.g. ones carried in
        // by an imported backup.
        DailyPuzzle.purgeStaleAttempts(this, DailyPuzzle.todayString())
        binding = ChooserBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // The top toolbar is the support action bar now (Settings and
        // Help live there, via TopBar); the bottom bar is the tab bar.
        // The title stays up top.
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
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomBar.root) { v, windowInsets ->
            // Edge-to-edge pattern: extend the bar behind the navigation bar
            // (padding) and grow its height by the same amount, so the tabs
            // always keep their full action-bar height instead of being
            // crushed by the inset. Just adding padding inside the fixed
            // height squeezes the tabs to nothing on 3-button nav.
            // Sides are padded too, so in landscape the tabs never slide
            // under a side navigation bar.
            val insets = selfHandledInsets(windowInsets)
            if (TabBar.isWideShell(resources)) {
                // Wide shell: the bar is the sidebar — full pane
                // height, never grown; it takes its own edge's inset
                // as padding plus the bottom inset for the last tab.
                // The toolbar sits in the pane: opposite edge only.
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
                // The pills bar spans the pane's full width: it
                // takes the pane's screen-edge insets itself, or
                // the end pill runs under the nav bar / off the
                // edge (Fernando's landscape report, 2026-12-01).
                binding.bottomStack.updatePadding(
                    left = if (rightSide) insets.left else 0,
                    right = if (rightSide) 0 else insets.right,
                )
            } else {
                v.updatePadding(left = insets.left, right = insets.right, bottom = insets.bottom)
                v.updateLayoutParams { height = bottomBarHeightPx() + insets.bottom }
                // The top AppBarLayout's fitsSystemWindows only handles the
                // status bar, never the sides, so in landscape the title
                // slides under a side navigation bar. Pad the toolbar's sides
                // here, where the insets are known good.
                binding.toolbar.updatePadding(left = insets.left, right = insets.right)
            }
            // Single source of truth for clearance: the list clears the bar
            // by the bar's full grown height (this runs after the table's own
            // inset listener, so it wins if the two ever disagree).
            applyTableInsets(windowInsets)
            WindowInsetsCompat.CONSUMED
        }
        buildViews()
        TabBar.applySidebarSide(this, binding.bottomBar.root)
        TabBar.bind(
            this, binding.bottomBar, TabBar.Tab.GAMES,
            prefs.getBoolean(HOME_DASHBOARD_KEY, true),
        )
        binding.randomPill.setOnClickListener { GameLauncher.showRandomPopup(this, it) }
        binding.loadPill.setOnClickListener { loadGame() }
        // Automatic update check (Fernando, 2026-10-31): default-on,
        // throttled to once a day inside UpdateChecker.
        UpdateChecker.maybeAutoCheck(this)
        ViewCompat.setOnApplyWindowInsetsListener(binding.table) { v, windowInsets ->
            applyTableInsets(windowInsets)
            rethinkColumns(false)
            WindowInsetsCompat.CONSUMED
        }
        binding.scrollView.viewTreeObserver.addOnGlobalLayoutListener {
            if (scrollToOnNextLayout != null) {
                val v: View = itemBindings[scrollToOnNextLayout]!!.root
                binding.scrollView.requestChildRectangleOnScreen(
                    v,
                    Rect(0, 0, v.width, v.height),
                    true
                )
                scrollToOnNextLayout = null
            }
        }
        enableTableAnimations()
        maybeShowFirstRunHint()
        // Tab bar stays put (Round 1 fixes, round 9): when the
        // dashboard is home, Back here reveals it underneath — kill
        // the default slide so the bar doesn't ride along. When the
        // chooser itself is home, Back exits the app with the normal
        // animation instead.
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (prefs.getBoolean(HOME_DASHBOARD_KEY, true)) {
                        finish()
                        overridePendingTransition(0, 0)
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            },
        )
    }

    /**
     * First-run hint (ROADMAP v0.6.0): a one-shot coachmark on first
     * open explaining the starred section and the common names in the
     * descriptions. The seen
     * flag lives in a dedicated SharedPreferences file, NOT in the
     * default or state stores: Backup exports exactly those two
     * stores wholesale, so a flag in either would ride along in every
     * backup and a restore could resurrect or erase it. Out here
     * (same precedent as GameView's "pattern_clues" file) the flag is
     * purely local — export never reads this file, import never
     * touches it, and a restore can never break or be broken by it.
     * The flag is written before the dialog shows, so the hint can
     * never appear twice even if the process dies with it on screen.
     */
    private fun maybeShowFirstRunHint() {
        val hintPrefs = getSharedPreferences(FIRST_RUN_PREFS_NAME, MODE_PRIVATE)
        if (hintPrefs.getBoolean(FIRST_RUN_HINT_SEEN_KEY, false)) return
        hintPrefs.edit { putBoolean(FIRST_RUN_HINT_SEEN_KEY, true) }
        AlertDialog.Builder(this)
            .setTitle(R.string.first_run_hint_title)
            .setMessage(R.string.first_run_hint_message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        TabBar.applySidebarSide(this, binding.bottomBar.root)
        resumeTime = System.nanoTime()
        var currentBackend: BackendName? = null
        val state = getSharedPreferences(STATE_PREFS_NAME, MODE_PRIVATE)
        if (state.contains(SAVED_BACKEND)) {
            currentBackend = byLowerCase(state.getString(SAVED_BACKEND, null))
        }
        BackendName.all.forEach {
            val isCurrent = it === currentBackend
            itemBindings[it]!!.root.isActivated = isCurrent
            if (isCurrent) {
                // wait until we know the size
                scrollToOnNextLayout = it
            }
        }
        refreshBadges()
    }

    private fun enableTableAnimations() {
        binding.table.layoutTransition = LayoutTransition().apply {
            enableTransitionType(LayoutTransition.CHANGING)
        }
        // Learn the grid's real content width once laid out, so the
        // section headers can span exactly it (rethinkColumns computes
        // cell widths from the window size, which leaves a remainder
        // the item columns absorb via their weights — the headers
        // must follow the measured width, not the computed one).
        binding.table.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            val w = right - left - binding.table.paddingLeft - binding.table.paddingRight
            if (w > 0 && w != gridWidthPx && right - left != oldRight - oldLeft) {
                gridWidthPx = w
                rethinkColumns(true)
            }
        }
    }

    private fun buildViews() {
        itemBindings.clear()
        BackendName.all.forEach { backend ->
            with (ListItemBinding.inflate(layoutInflater)) {
                itemBindings[backend] = this
                if (itemBindings.size == 1) {
                    // First item: capture the layout's own gravities so
                    // leaving "Icons with names" restores them exactly.
                    origHighlightGravity = currentGameHighlight.gravity
                    origTextGravity = text.gravity
                }
                icon.setImageDrawable(backend.icon(this@GameChooser))
                setItemText(this, backend)
                text.visibility = if (useGrid && !showGridNames) GONE else VISIBLE
                // Icons-only tiles hide the name label, which would leave
                // the tile silent for TalkBack: name it on the row itself.
                // (In the labelled modes the visible text speaks for the
                // row, so no description is set there.)
                root.contentDescription =
                    if (useGrid && !showGridNames) backend.displayName else null
                applyItemLayout(this)
                // Star toggle button: list mode only. Tapping it stars/unstars
                // exactly like long-pressing the row; the button shows an
                // outline when unstarred and the filled star when starred.
                starToggle.tag = backend
                starToggle.visibility = if (useGrid) GONE else VISIBLE
                starToggle.setOnClickListener { toggleStarred(backend) }
                with (root) {
                    ignoreTouchAfterResume()
                    setOnClickListener {
                        startActivity(Intent(this@GameChooser, GamePlay::class.java).apply {
                            data = Uri.fromParts(GamePlay.OUR_SCHEME, backend.toString(), null)
                        })
                    }
                    setOnLongClickListener {
                        toggleStarred(backend)
                        true
                    }
                    isFocusable = true
                    layoutParams = mkLayoutParams()
                }
                binding.table.addView(root)
            }
        }
        rethinkColumns(true)
        refreshBadges()
    }

    /**
     * Sets a chooser row's text: just the puzzle name in "Names only" and
     * "Icons with names" modes, name plus description in "Show
     * descriptions" mode. The icon and star toggle are the same in both
     * list modes. Grid tiles get a smaller name style so labels fit on
     * one line under the icon.
     */
    private fun setItemText(binding: ListItemBinding, backend: BackendName) {
        binding.text.text = SpannableStringBuilder(backend.displayName).apply {
            setSpan(
                TextAppearanceSpan(this@GameChooser,
                    if (showGridNames) R.style.ChooserItemNameGrid
                    else R.style.ChooserItemName),
                0, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            if (showDescriptions) {
                append(": ")
                append(getString(backend.description))
                // Common names, so players recognize them: Solo is
                // Sudoku, Pattern is Nonograms (Nintendo's Picross),
                // Loopy is Slitherlink.
                when (backend) {
                    SOLO -> append(" aka Sudoku")
                    PATTERN -> append(" aka Nonograms / Picross")
                    LOOPY -> append(" aka Slitherlink")
                    else -> {}
                }
                // TalkBack support tag (verified Describe level), so
                // the description states what Describe can do here.
                TalkBackSupport.tag(this@GameChooser, backend)?.let {
                    append(" · ").append(it)
                }
            }
        }
    }

    /**
     * Arranges a shared item view for the current chooser mode. List modes
     * keep the horizontal row (icon, name, star toggle). "Icons with
     * names" stacks the tile vertically: icon over a centered name label.
     * The star toggle stays hidden in both grid modes; long-press still
     * stars, and the small corner star badge still marks starred games.
     */
    private fun applyItemLayout(binding: ListItemBinding) {
        if (showGridNames) {
            binding.currentGameHighlight.orientation = LinearLayout.VERTICAL
            binding.currentGameHighlight.gravity = Gravity.CENTER_HORIZONTAL
            binding.text.updateLayoutParams<LinearLayout.LayoutParams> {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                weight = 0f
            }
            binding.text.gravity = Gravity.CENTER_HORIZONTAL
            // One line per label; a name too long for a forced-4 tile
            // shows an ellipsis instead of clipping mid-word.
            binding.text.maxLines = 1
            binding.text.ellipsize = TextUtils.TruncateAt.END
        } else {
            binding.currentGameHighlight.orientation = LinearLayout.HORIZONTAL
            binding.currentGameHighlight.gravity = origHighlightGravity
            binding.text.updateLayoutParams<LinearLayout.LayoutParams> {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                weight = 1f
            }
            binding.text.gravity = origTextGravity
            binding.text.maxLines = Int.MAX_VALUE
            binding.text.ellipsize = null
        }
    }

    @SuppressLint("ClickableViewAccessibility") // Does not define a new click mechanism
    private fun View.ignoreTouchAfterResume() {
        setOnTouchListener { _: View?, _: MotionEvent? -> System.nanoTime() - resumeTime < 300000000 }
    }

    private fun mkLayoutParams(): GridLayout.LayoutParams =
        GridLayout.LayoutParams().apply { setGravity(Gravity.CENTER_HORIZONTAL) }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val isNight = NightModeHelper.isNight(resources.configuration)
        if (wasNight != isNight) {
            BackendName.all.forEach {
                itemBindings[it]!!.icon.setImageDrawable(it.icon(this))
            }
        }
        rethinkColumns(wasNight != isNight)
        // https://github.com/chrisboyle/sgtpuzzles/issues/227
        menu?.let {
            it.clear()
            onCreateOptionsMenu(it)
        }
        wasNight = isNight
    }

    /**
     * Tile width for "Icons with names": just wide enough for the longest
     * puzzle name at label size (Small, sans-serif-light, matching the
     * grid label style), plus the label/highlight side padding, rounded
     * up so the longest name never wraps. Icons then grow to fill the
     * tile instead of floating in a wide cell.
     */
    private fun gridNamesTileWidthDip(): Int {
        val dm = resources.displayMetrics
        val paint = Paint().apply {
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, dm)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        var maxPx = 0f
        BackendName.all.forEach { maxPx = maxOf(maxPx, paint.measureText(it.displayName)) }
        // TextView side padding (8dip each) + highlight padding (2dip each).
        return ceil(maxPx / dm.density + 20).toInt()
    }

    private var columns = 0
    private var colWidthPx = 0

    /** The grid's measured content width, learned from layout. The
     * section headers span it exactly (see setGridCells). */
    private var gridWidthPx = 0
    private fun rethinkColumns(force: Boolean) {
        val dm = resources.displayMetrics
        val insets = ViewCompat.getRootWindowInsets(binding.root)?.getInsets(systemBars() or displayCutout() or ime())
        // In the wide shell the sidebar takes 96dp of the window's
        // width; the grid lives in the remaining pane. Counting the
        // full window width buys one column too many and the last
        // column spills off the pane's edge (Fernando's landscape
        // report, 2026-12-02).
        val sidebarPx = if (TabBar.isWideShell(resources)) (TabBar.SIDEBAR_WIDTH_DP * dm.density).roundToInt() else 0
        val screenWidthPx = (dm.widthPixels - (insets?.left ?: 0) - (insets?.right ?: 0) - sidebarPx).toDouble()
        val colWidthDipNeeded = if (showGridNames) gridNamesTileWidthDip()
            else if (useGrid) 72 else 298
        val screenWidthDip = screenWidthPx / dm.density
        var newColumns = floor(screenWidthDip / colWidthDipNeeded).toInt().coerceAtLeast(1)
        val newColWidthPx = floor(screenWidthPx / newColumns).toInt()
        if (force || columns != newColumns || colWidthPx != newColWidthPx) {
            columns = newColumns
            colWidthPx = newColWidthPx
            val (starred, others) = BackendName.all.partition { isStarred(it) }
            val anyStarred = starred.isNotEmpty()
            binding.gamesStarred.visibility = if (anyStarred) VISIBLE else GONE
            var row = 0
            if (anyStarred) {
                setGridCells(binding.gamesStarred, 0, row++, columns)
                row = setViewsGridCells(row, starred.map {itemBindings[it]!!}, true)
            }
            binding.gamesOthers.setText(if (anyStarred) R.string.games_others else R.string.games_others_none_starred)
            setGridCells(binding.gamesOthers, 0, row++, columns)
            setViewsGridCells(row, others.map {itemBindings[it]!!}, false)
        }
    }

    private fun setGridCells(v: View, x: Int, y: Int, w: Int) {
        v.layoutParams = (v.layoutParams as GridLayout.LayoutParams).apply {
            // Grid-mode section headers span the grid's measured
            // width (learned in enableTableAnimations) so their
            // background band runs the grid's full width, matching
            // the weight-widened columns. Until the first layout
            // pass the computed width stands. (Build #46 tried
            // width 0 + FILL instead: GridLayout collapsed the
            // header to zero width and its text wrapped into a
            // screen-high stack — do not repeat.)
            width = if (useGrid && w > 1 && gridWidthPx > 0) gridWidthPx else colWidthPx * w
            // Grid-mode item cells carry an equal column weight so
            // GridLayout shares any spare width (the pane is rarely
            // an exact multiple of the cell width) evenly across all
            // columns. Without weights the spare width piles into
            // the last column, leaving a visibly wider gap before it
            // (Fernando's landscape report, 2026-12-04).
            columnSpec = if (useGrid && w == 1) {
                GridLayout.spec(x, w, GridLayout.CENTER, 1f)
            } else {
                GridLayout.spec(x, w, GridLayout.START)
            }
            rowSpec = GridLayout.spec(y, 1, GridLayout.START)
            setGravity(if (useGrid && w == 1) Gravity.CENTER_HORIZONTAL else Gravity.START)
        }
    }

    private fun setViewsGridCells(
        startRow: Int,
        itemBindings: List<ListItemBinding>,
        starred: Boolean
    ): Int {
        var col = 0
        var row = startRow
        itemBindings.forEach {
            // The on-icon star overlay is grid modes only: in list
            // modes the star toggle at the row's right edge already
            // shows (and changes) the same state.
            it.star.visibility = if (starred && useGrid) VISIBLE else GONE
            // In list modes the row stretches to the full cell width: the
            // name text (weight 1) then pushes the star toggle to the right
            // edge, and the current-game highlight covers the whole row.
            // "Icons with names" also stretches, so the tile's highlight
            // covers the whole cell and the label centers across it.
            // Icons-only grid mode keeps wrap_content so icons stay
            // centered in cells.
            it.currentGameHighlight.updateLayoutParams {
                width = if (useGrid && !showGridNames) ViewGroup.LayoutParams.WRAP_CONTENT
                        else ViewGroup.LayoutParams.MATCH_PARENT
            }
            // In "Icons with names" the icon grows to fill the tile (cell
            // width minus a small margin) instead of floating at 64dip in
            // a wide cell. Other modes keep the fixed 64dip icon. This
            // runs on every layout pass, so switching modes restores the
            // icon size too.
            val iconSizePx = if (showGridNames) {
                colWidthPx - TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 8f, resources.displayMetrics).toInt()
            } else {
                TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 64f, resources.displayMetrics).toInt()
            }
            it.icon.updateLayoutParams { width = iconSizePx; height = iconSizePx }
            (it.icon.parent as View).updateLayoutParams {
                width = iconSizePx; height = iconSizePx
            }
            // Star toggle button state follows the same starred state; the
            // group this row was placed in tells us what that state is.
            val backend = it.starToggle.tag as BackendName
            it.starToggle.setImageResource(
                if (starred) R.drawable.ic_star else R.drawable.ic_star_outline)
            it.starToggle.contentDescription = getString(
                if (starred) R.string.unstar_game else R.string.star_game,
                backend.displayName)
            if (col >= columns) {
                col = 0
                row++
            }
            setGridCells(it.root, col++, row, 1)
        }
        row++
        return row
    }

    private fun isStarred(game: BackendName): Boolean = Companion.isStarred(this, game)

    private fun toggleStarred(game: BackendName) {
        prefs.edit { putBoolean("starred_$game", !isStarred(game)) }
        rethinkColumns(true)
    }

    /**
     * Recomputes every tile's completion badge and its spoken state
     * from current bests. A badge shows once at least one of the
     * puzzle's presets is legitimately solved: a check ringed by a
     * progress arc, turning solid gold at 100% (every preset solved).
     * Runs on resume — bests change while playing, and the Settings
     * toggle for badges lives behind this screen too.
     */
    private fun refreshBadges() {
        val show = PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean(SHOW_COMPLETION_BADGES_KEY, true)
        val iconsOnly = useGrid && !showGridNames
        BackendName.all.forEach { backend ->
            val binding = itemBindings[backend] ?: return@forEach
            val presets = if (show) GameLauncher.presetsFor(backend) else emptyList()
            val solved = presets.count { GameLauncher.hasBest(this, backend, it) }
            val badged = show && presets.isNotEmpty() && solved > 0
            // The badge's home depends on the mode: on the icon in the
            // grid modes, beside the star toggle in the list modes
            // (where the right edge is the row's status column).
            val home = if (useGrid) binding.clearedBadge else binding.clearedBadgeList
            val away = if (useGrid) binding.clearedBadgeList else binding.clearedBadge
            away.visibility = GONE
            if (badged) {
                home.visibility = VISIBLE
                home.setImageDrawable(
                    ClearedBadgeDrawable(
                        solved.toFloat() / presets.size,
                        solved == presets.size,
                    )
                )
            } else {
                home.visibility = GONE
            }
            // Spoken state rides on the row's content description,
            // layered over the same baseline buildViews uses: the
            // plain name in icons-only mode, nothing (children speak)
            // elsewhere. With a badge, the base becomes the name — or
            // the row's full visible text in labelled modes — plus
            // the badge suffix. The TalkBack support tag layers on
            // the same way: appended to whatever is spoken here,
            // unless the base already contains it (in descriptions
            // mode the visible text carries the tag, and in that
            // mode an untagged-by-badge row stays description-less
            // so the visible text speaks it directly).
            val tag = TalkBackSupport.tag(this, backend)
            fun spoken(base: String): String =
                if (tag == null || base.contains(tag)) base else "$base. $tag"
            // In descriptions mode the visible text already ends with
            // the tag; strip it from the base so every mode speaks the
            // same order — name/description, badge state, then tag.
            var baseText =
                if (iconsOnly) backend.displayName else binding.text.text.toString()
            if (tag != null) baseText = baseText.replace(" · $tag", "")
            binding.root.contentDescription = when {
                badged && solved == presets.size -> spoken(
                    getString(R.string.badge_cleared_label, baseText),
                )
                badged -> spoken(
                    getString(
                        R.string.badge_progress_label,
                        baseText, solved, presets.size,
                    ),
                )
                iconsOnly -> spoken(backend.displayName)
                tag != null && !showDescriptions -> spoken(baseText)
                else -> null
            }
        }
    }

    /**
     * The top bar's menu is the shared TopBar (Settings / Help).
     * The old menu's daily entry is gone — Play and Practice live
     * on the dashboard's daily card now, and the daily pop-up that
     * used to reopen from a daily game's "Other game" exit was
     * removed in round 26: exiting a daily lands back on the
     * screen that launched it. Random / Load are the pinned pills.
     */
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        this.menu = menu
        return TopBar.onCreateOptionsMenu(this, menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        if (TopBar.onOptionsItemSelected(
                this, binding.toolbar, item,
                aboutThisPage = { showAboutThisPage() },
            )
        ) {
            // https://issuetracker.google.com/issues/36994881
            invalidateOptionsMenu()
            true
        } else super.onOptionsItemSelected(item)

    /**
     * "About this page" (Help menu, Round 1 fixes, round 17): the
     * Games welcome, on demand — the same text as the one-shot
     * first-run hint, so a returning user can re-read it any time.
     */
    private fun showAboutThisPage() {
        AlertDialog.Builder(this)
            .setTitle(R.string.about_this_page)
            .setMessage(R.string.first_run_hint_message)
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
     * The system-bar insets this screen handles itself. The root layout does
     * not fitSystemWindows, so these listeners are the single source of truth
     * — but only when the window actually draws edge-to-edge. Edge-to-edge is
     * enforced on Android 15+ for this app's targetSdk; on older versions the
     * decor reserves the system-bar areas itself, so applying the insets
     * again would double-count them.
     */
    private fun selfHandledInsets(windowInsets: WindowInsetsCompat): Insets =
        if (Build.VERSION.SDK_INT >= 35) windowInsets.getInsets(systemBars())
        else Insets.NONE

    /**
     * Applies the table's side and bottom clearance. Sides use the same
     * inset union rethinkColumns measures the grid from (system bars,
     * cutout, keyboard), so the grid fills the table exactly: padding from
     * system bars alone leaves the table wider than the grid whenever a
     * cutout sits on a side edge, and the grid ends early with a dead gap
     * after the last column. Gated like selfHandledInsets: below API 35
     * the decor reserves the bar areas itself.
     */
    private fun applyTableInsets(windowInsets: WindowInsetsCompat) {
        val insets = selfHandledInsets(windowInsets)
        val sides = if (Build.VERSION.SDK_INT >= 35)
            windowInsets.getInsets(systemBars() or displayCutout() or ime())
        else Insets.NONE
        // Wide shell: the bar is the sidebar — the table starts at
        // the pane's own edge on the sidebar side (no window inset
        // there) and clears only the pills bar at the bottom.
        val wide = TabBar.isWideShell(resources)
        val rightSide = wide && TabBar.sidebarOnRight(this)
        binding.table.updatePadding(
            left = if (wide && !rightSide) 0 else sides.left,
            right = if (rightSide) 0 else sides.right,
            // Clear the bar's grown height and the pinned pills bar
            // above it (60dp: 8 + 44 + 8, round 24), plus the largest
            // of the nav-bar / cutout / keyboard insets at the bottom
            // edge, plus a margin.
            bottom = (if (wide) 0 else bottomBarHeightPx()) +
                (60 * resources.displayMetrics.density).roundToInt() + max(
                insets.bottom,
                windowInsets.getInsets(displayCutout() or ime()).bottom
            ) + (8 * resources.displayMetrics.density).roundToInt()
        )
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
        if (key != CHOOSER_STYLE_KEY) return
        val style = prefs.getString(CHOOSER_STYLE_KEY, "list")
        val newGrid = style == "grid" || style == "gridnames"
        val newShowDescriptions = style == "list"
        val newShowGridNames = style == "gridnames"
        if (useGrid == newGrid && showDescriptions == newShowDescriptions
            && showGridNames == newShowGridNames) return
        useGrid = newGrid
        showDescriptions = newShowDescriptions
        showGridNames = newShowGridNames
        itemBindings.forEach { (backend, binding) ->
            setItemText(binding, backend)
            binding.text.visibility = if (useGrid && !showGridNames) GONE else VISIBLE
            binding.starToggle.visibility = if (useGrid) GONE else VISIBLE
            applyItemLayout(binding)
        }
        rethinkColumns(true)
    }

    companion object {

        /** Dedicated store for the first-run hint's seen flag (see
         * [maybeShowFirstRunHint] for why it stays out of the two
         * Backup-exported stores). */
        private const val FIRST_RUN_PREFS_NAME = "first_run"
        private const val FIRST_RUN_HINT_SEEN_KEY = "first_run_hint_seen"

        private val DEFAULT_STARRED = setOf(SOLO, PATTERN, MINES, LOOPY)

        /**
         * Whether [game] is starred, from the same default-prefs store the
         * chooser uses — so the stats screen's per-puzzle picker shows
         * exactly the main menu's Starred section.
         */
        fun isStarred(context: Context, game: BackendName): Boolean =
            PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean("starred_$game", DEFAULT_STARRED.contains(game))

    }
}