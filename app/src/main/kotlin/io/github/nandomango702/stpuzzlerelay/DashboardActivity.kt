package io.github.nandomango702.stpuzzlerelay

import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type.displayCutout
import androidx.core.view.WindowInsetsCompat.Type.ime
import androidx.core.view.WindowInsetsCompat.Type.systemBars
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.preference.PreferenceManager
import io.github.nandomango702.stpuzzlerelay.backend.BackendName
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.CHOOSER_STYLE_KEY
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.HOME_DASHBOARD_KEY
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.STATE_PREFS_NAME
import io.github.nandomango702.stpuzzlerelay.daily.DailyPuzzle
import io.github.nandomango702.stpuzzlerelay.databinding.ActivityDashboardBinding
import io.github.nandomango702.stpuzzlerelay.playlist.PlaylistStore
import kotlin.math.roundToInt

/**
 * The home dashboard (v0.8.0 Round 1): the locked mockup as a screen.
 * Slim status line (solves today + best time today), Continue (hero +
 * horizontal rail of ongoing boards), Random / Load pills, and the
 * daily card, over the shared tab bar. Every card and row is ONE focusable element speaking a full summary; the
 * buttons drawn inside them (Resume, Continue) are visual only.
 *
 * Sections hide when they have nothing to show (no ongoing boards).
 * Data refreshes on every resume, so returning from a game updates
 * the numbers without a relaunch.
 */
class DashboardActivity : ActivityWithLoadButton() {
    private lateinit var binding: ActivityDashboardBinding
    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        binding = ActivityDashboardBinding.inflate(layoutInflater)
        setContentView(binding.root)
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
            // Same edge-to-edge pattern as the chooser: extend the bar
            // behind the navigation bar (padding) and grow its height by
            // the same amount, so the tabs always keep their full height.
            val insets = selfHandledInsets(windowInsets)
            if (TabBar.isWideShell(resources)) {
                // Wide shell: the bar is the sidebar. Its height is
                // the pane's — never grown — and it takes its own
                // edge's (cutout / side nav) inset as padding, plus
                // the bottom inset so the last tab clears the gesture
                // bar. The toolbar sits in the pane and takes the
                // opposite edge's inset.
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
                binding.toolbar.updatePadding(left = insets.left, right = insets.right)
            }
            applyContentInsets(windowInsets)
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.scrollView) { v, windowInsets ->
            applyContentInsets(windowInsets)
            WindowInsetsCompat.CONSUMED
        }
        TabBar.applySidebarSide(this, binding.bottomBar.root)
        TabBar.bind(this, binding.bottomBar, TabBar.Tab.DASHBOARD, isDashboardHome())
        binding.randomPill.setOnClickListener { GameLauncher.showRandomPopup(this, it) }
        binding.loadPill.setOnClickListener { loadGame() }
        // Automatic update check (Fernando, 2026-10-31): default-on,
        // throttled to once a day inside UpdateChecker. Home is where
        // the check belongs now; the chooser keeps its own call for
        // the toggle-off path, and the throttle makes the pair safe.
        UpdateChecker.maybeAutoCheck(this)
        clearLayoutTestSeeds()
        refreshAll()
        maybeShowDashboardWelcome()
    }

    override fun onResume() {
        super.onResume()
        TabBar.applySidebarSide(this, binding.bottomBar.root)
        refreshAll()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Day/night flips arrive here (configChanges holds uiMode):
        // re-read the icons and the data instead of going stale.
        refreshAll()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean =
        TopBar.onCreateOptionsMenu(this, menu)

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        if (TopBar.onOptionsItemSelected(
                this, binding.toolbar, item,
                aboutThisPage = { showAboutThisPage() },
            )
        ) true
        else super.onOptionsItemSelected(item)

    /**
     * "About this page" (Help menu, Round 1 fixes, round 17): the
     * dashboard welcome, on demand — the same text as the one-shot
     * welcome dialog, so a returning user can re-read it any time.
     * Round 20: the About dailies info rides along at the end,
     * because the dailies live here — Fernando asked for it in this
     * pop-up rather than as its own Help entry.
     */
    private fun showAboutThisPage() {
        AlertDialog.Builder(this)
            .setTitle(R.string.about_this_page)
            .setMessage(
                getString(R.string.dashboard_welcome_message) + "\n\n" +
                    getString(R.string.daily_about_text),
            )
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun isDashboardHome(): Boolean =
        prefs.getBoolean(HOME_DASHBOARD_KEY, true)

    /**
     * Icons-only chooser style (Round 1 fixes, round 12): the
     * chooser's "grid" style shows icons with no names, and the
     * dashboard's Continue zone follows it — the puzzle name hides,
     * the preset stays, and the icon grows into the freed space.
     * TalkBack still speaks the name (the card's contentDescription
     * keeps it), exactly like the chooser's icons-only tiles.
     */
    private fun isIconsOnly(): Boolean =
        prefs.getString(CHOOSER_STYLE_KEY, "list") == "grid"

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

    /** Pads the scrolling content so the last card clears the
     * pinned pills bar (60dp: 8 + 44 + 8, round 24) and the tab bar.
     * In the wide shell the tab bar is the sidebar: no bar height at
     * the bottom (the pills alone), and no left window inset (the
     * sidebar owns that edge). */
    private fun applyContentInsets(windowInsets: WindowInsetsCompat) {
        val insets = selfHandledInsets(windowInsets)
        val sides = if (Build.VERSION.SDK_INT >= 35)
            windowInsets.getInsets(systemBars() or displayCutout() or ime())
        else androidx.core.graphics.Insets.NONE
        val wide = TabBar.isWideShell(resources)
        val rightSide = wide && TabBar.sidebarOnRight(this)
        binding.dashboardContent.updatePadding(
            left = (if (wide && !rightSide) 0 else sides.left) +
                (12 * resources.displayMetrics.density).roundToInt(),
            right = (if (rightSide) 0 else sides.right) +
                (12 * resources.displayMetrics.density).roundToInt(),
            bottom = (if (wide) 0 else bottomBarHeightPx()) +
                (60 * resources.displayMetrics.density).roundToInt() + maxOf(
                insets.bottom,
                windowInsets.getInsets(displayCutout() or ime()).bottom,
            ) + (8 * resources.displayMetrics.density).roundToInt(),
        )
    }

    private fun refreshAll() {
        val state = getSharedPreferences(STATE_PREFS_NAME, MODE_PRIVATE)
        val today = DailyPuzzle.todayString()
        refreshStatus(state.all)
        val ongoing = DashboardData.collectOngoing(state.all, resumableDailyAttempts(today))
        refreshContinue(ongoing)
        refreshDaily(today)
    }

    /** In-progress daily attempts for [today], for the Continue zone. */
    private fun resumableDailyAttempts(today: String): List<DashboardData.DailyAttempt> {
        val backend = try {
            DailyPuzzle.backendForDate(this, today)
        } catch (_: Exception) {
            return emptyList()
        }
        val modes = try {
            DailyPuzzle.modesFor(backend)
        } catch (_: Exception) {
            return emptyList()
        }
        return modes.mapNotNull { (mode, params) ->
            if (!DailyPuzzle.hasResumableAttempt(this, today, mode)) return@mapNotNull null
            DashboardData.DailyAttempt(
                backend = backend.toString(),
                params = params,
                hard = mode == DailyPuzzle.Mode.HARD,
                date = today,
                timerMs = DailyPuzzle.attemptTimer(this, today, mode),
                lastPlayedMs = DailyPuzzle.attemptLastPlayed(this, today, mode)
                    .takeIf { it >= 0 } ?: 0,
            )
        }
    }

    private fun refreshStatus(stateAll: Map<String, *>) {
        val longs = stateAll.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
        val stats = DashboardData.todayStats(longs, DailyPuzzle.todayString())
        binding.statusLine.text = if (stats.solvesToday > 0 && stats.bestTimeTodayMs != null) {
            resources.getQuantityString(
                R.plurals.dashboard_status_today,
                stats.solvesToday,
                stats.solvesToday,
                DashboardData.formatTimeMs(stats.bestTimeTodayMs),
            )
        } else {
            getString(R.string.dashboard_status_none)
        }
    }

    private fun refreshContinue(ongoing: List<DashboardData.OngoingGame>) {
        val hero = ongoing.firstOrNull()
        binding.continueSection.visibility = if (hero == null) View.GONE else View.VISIBLE
        if (hero == null) return
        bindHero(hero)
        val rest = ongoing.drop(1).take(4)
        val grid = binding.ongoingGrid
        if (grid != null) {
            // Wide two-pane form (720dp and up): the next four ongoing
            // games sit in a fixed 2x2 grid under the hero — no
            // sideways rail, no scroll hint. Built as two rows of two
            // weighted slots; an empty slot keeps its half of the row
            // (a spacer), so 1-3 cards still read as a grid, matching
            // the web layout. (A GridLayout only shares space between
            // columns that hold weighted children, so a lone card
            // stretched full width — Fernando's report, 2026-12-01.)
            grid.removeAllViews()
            for (r in 0 until (rest.size + 1) / 2) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { if (r > 0) topMargin = dp(8) }
                }
                for (c in 0..1) {
                    val i = r * 2 + c
                    if (i < rest.size) {
                        val card = buildRailCard(rest[i])
                        card.layoutParams = LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.MATCH_PARENT, 1f,
                        ).apply {
                            marginStart = if (c == 0) 0 else dp(4)
                            marginEnd = if (c == 0) dp(4) else 0
                        }
                        row.addView(card)
                    } else {
                        row.addView(View(this).apply {
                            layoutParams = LinearLayout.LayoutParams(0, 0, 1f)
                        })
                    }
                }
                grid.addView(row)
            }
            grid.visibility = if (rest.isEmpty()) View.GONE else View.VISIBLE
            binding.continueHint.visibility = View.GONE
            return
        }
        binding.ongoingRail?.removeAllViews()
        for (game in rest) binding.ongoingRail?.addView(buildRailCard(game))
        binding.ongoingRailScroll?.visibility =
            if (rest.isEmpty()) View.GONE else View.VISIBLE
        binding.continueHint.visibility = if (rest.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Resumes [game]: same intent the chooser row / playlist / daily picker would build. */
    private fun resumeGame(game: DashboardData.OngoingGame) {
        when (val context = game.context) {
            is DashboardData.OngoingContext.Daily -> GameLauncher.launchDaily(
                this, context.date,
                if (context.hard) DailyPuzzle.Mode.HARD else DailyPuzzle.Mode.EASY,
                game.params, GamePlay.ORIGIN_DASHBOARD,
            )
            is DashboardData.OngoingContext.Playlist -> {
                val playlist = PlaylistStore.load(this)
                    .firstOrNull { it.name == context.name }
                val order = playlist?.sessionGames
                if (order != null) {
                    GameLauncher.launchPlaylistGame(
                        this, context.name, order, playlist.sessionIndex,
                        fresh = false, GamePlay.ORIGIN_DASHBOARD,
                    )
                } else {
                    // The run ended while the board was still saved: fall
                    // back to a plain launch of the puzzle itself.
                    BackendName.byLowerCase(game.backend)?.let {
                        GameLauncher.launchBackend(this, it, GamePlay.ORIGIN_DASHBOARD)
                    }
                }
            }
            is DashboardData.OngoingContext.General -> {
                BackendName.byLowerCase(game.backend)?.let {
                    GameLauncher.launchBackend(this, it, GamePlay.ORIGIN_DASHBOARD)
                }
            }
        }
    }

    private fun bindHero(game: DashboardData.OngoingGame) {
        val backend = BackendName.byLowerCase(game.backend) ?: return
        val iconsOnly = isIconsOnly()
        // Icons-only: the name hides and the icon grows into the
        // freed space (56dp -> 72dp); the preset, context and time
        // lines stay, so the card still says which board it is.
        binding.heroName.visibility = if (iconsOnly) View.GONE else View.VISIBLE
        val heroIconSize = dp(if (iconsOnly) 72 else 56)
        binding.heroIcon.updateLayoutParams {
            width = heroIconSize
            height = heroIconSize
        }
        binding.heroIcon.setImageDrawable(backend.icon(this))
        binding.heroName.text = backend.displayName
        val preset = GameLauncher.presetTitleFor(backend, game.params)
        val contextLabel = when (val context = game.context) {
            is DashboardData.OngoingContext.Playlist ->
                getString(R.string.dashboard_playlist_context, context.name)
            is DashboardData.OngoingContext.Daily ->
                getString(
                    R.string.dashboard_daily_context,
                    getString(
                        if (context.hard) R.string.daily_hard else R.string.daily_easy,
                    ),
                )
            is DashboardData.OngoingContext.General -> null
        }
        binding.heroContext.text = listOfNotNull(preset, contextLabel).joinToString(" · ")
        binding.heroContext.visibility =
            if (preset == null && contextLabel == null) View.GONE else View.VISIBLE
        val timeIn = timeInText(game.timerMs)
        binding.heroTime.text = timeIn ?: ""
        binding.heroTime.visibility = if (timeIn != null) View.VISIBLE else View.GONE
        binding.heroCard.contentDescription = heroDescription(backend, preset, contextLabel, timeIn)
        binding.heroCard.setOnClickListener { resumeGame(game) }
    }

    private fun heroDescription(
        backend: BackendName,
        preset: String?,
        contextLabel: String?,
        timeIn: String?,
    ): String {
        val parts = mutableListOf(backend.displayName)
        preset?.let { parts.add(it) }
        contextLabel?.let { parts.add(it) }
        timeIn?.let { parts.add(it) }
        parts.add(getString(R.string.dashboard_resume))
        return parts.joinToString(", ")
    }

    /** Elapsed time as "N min in" — or "N s in" under a minute, so an
     * ongoing board always shows the exact time it was left at (Round
     * 1 fixes, round 10). Null when no timer was ever saved. */
    private fun timeInText(timerMs: Long): String? = when {
        timerMs < 0 -> null
        timerMs / 60000 >= 1 -> getString(R.string.dashboard_time_in, (timerMs / 60000).toInt())
        else -> getString(R.string.dashboard_time_in_seconds, (timerMs / 1000).toInt())
    }

    /** One ongoing-game card for the horizontal rail (138dp, per the mockup). */
    private fun buildRailCard(game: DashboardData.OngoingGame): View {
        val backend = BackendName.byLowerCase(game.backend)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.dashboard_card_background)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(dp(138), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8)
            }
            isFocusable = true
            isClickable = true
        }
        val iconsOnly = isIconsOnly()
        val icon = ImageView(this).apply {
            // Icons-only: 56dp instead of 40dp, name hidden below.
            val size = dp(if (iconsOnly) 56 else 40)
            layoutParams = LinearLayout.LayoutParams(size, size)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            backend?.let { setImageDrawable(it.icon(this@DashboardActivity)) }
        }
        val name = TextView(this).apply {
            text = backend?.displayName ?: game.backend
            textSize = 15f
            setTypeface(null, android.graphics.Typeface.BOLD)
            // Round 1 fixes, round 22: the name sits BESIDE the icon,
            // in what was dead space at the card's top right, and a
            // two-word name wraps onto a second line there (Fernando:
            // "if it's like a two word name it takes two lines").
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
            ).apply { marginStart = dp(8) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = if (iconsOnly) View.GONE else View.VISIBLE
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(icon)
            addView(name)
        }
        val preset = TextView(this).apply {
            text = backend?.let { GameLauncher.presetTitleFor(it, game.params) } ?: ""
            textSize = 13f
            // Round 1 fixes, round 23: the preset WRAPS instead of
            // truncating — Fernando's screenshot of the layout test
            // showed Map's "20x15, 30 regions, Unreasonable" cut to
            // "20x15, 30 regi…", and he asked for the text under the
            // icon to wrap onto further lines so nothing is lost.
            // Up to 3 lines; every current title fits in 2. Two
            // lines are always reserved (an empty preset must not
            // make this card shorter than its neighbours), which
            // also makes the cards taller and squarer, as he asked.
            // (This supersedes round 4's one-line rule; the full
            // title still speaks in the card's contentDescription.)
            minLines = 2
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(
                ContextCompat.getColor(this@DashboardActivity, R.color.card_detail_text),
            )
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        // Round 1 feedback: the rail shows the elapsed time, not the
        // words "In progress" — same source as the hero
        // (OngoingGame.timerMs). Round 1 fixes, round 10: the exact
        // time always shows, even under a minute ("24s in"), via the
        // shared timeInText helper.
        // Round 1 fixes, round 3: the line ALWAYS reserves its space —
        // a card with no time yet was one line shorter than a card with
        // one, so the rail heights were uneven. With no saved timer the
        // text is empty but the line stays.
        val timeIn = timeInText(game.timerMs)
        val status = TextView(this).apply {
            text = timeIn ?: ""
            textSize = 13f
            minLines = 1
            setTextColor(
                ContextCompat.getColor(this@DashboardActivity, R.color.card_detail_text),
            )
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        card.addView(header)
        card.addView(preset)
        card.addView(status)
        val contextLabel = when (val context = game.context) {
            is DashboardData.OngoingContext.Playlist ->
                getString(R.string.dashboard_playlist_context, context.name)
            is DashboardData.OngoingContext.Daily ->
                getString(
                    R.string.dashboard_daily_context,
                    getString(
                        if (context.hard) R.string.daily_hard else R.string.daily_easy,
                    ),
                )
            is DashboardData.OngoingContext.General -> null
        }
        card.contentDescription = listOfNotNull(
            backend?.displayName,
            backend?.let { GameLauncher.presetTitleFor(it, game.params) },
            contextLabel,
            timeIn,
        ).joinToString(", ")
        card.setOnClickListener { resumeGame(game) }
        return card
    }

    private fun refreshDaily(today: String) {
        val backend = try {
            DailyPuzzle.backendForDate(this, today)
        } catch (_: Exception) {
            binding.dailyCard.visibility = View.GONE
            return
        }
        binding.dailyCard.visibility = View.VISIBLE
        // Round 1 fixes, round 13: the card names the puzzle — the
        // rows only ever said "Easy · 7x7 Easy", so nothing on the
        // dashboard said which puzzle today is. Both rows are the
        // same puzzle, so the name lives once, in the header.
        // Round 21: the header just says "Dailies", not "Today's
        // dailies" — the shorter word leaves the puzzle name more
        // room beside the date.
        // Round 24: the puzzle's icon joins the header, matching
        // the Continue cards. In icons-only mode the name leaves
        // the title (the chooser's rule, round 12) and the icon
        // grows into the freed space, like the hero's.
        val iconsOnly = isIconsOnly()
        binding.dailyTitle.text = if (iconsOnly) {
            getString(R.string.dashboard_dailies)
        } else {
            getString(R.string.dashboard_dailies) + " · " + backend.displayName
        }
        binding.dailyPuzzleIcon.setImageDrawable(backend.icon(this))
        val dailyIconSize = dp(if (iconsOnly) 44 else 32)
        binding.dailyPuzzleIcon.updateLayoutParams {
            width = dailyIconSize
            height = dailyIconSize
        }
        binding.dailyDate.text = java.text.SimpleDateFormat(
            "EEE, MMM d", java.util.Locale.getDefault(),
        ).format(java.util.Calendar.getInstance().time)
        val cards = try {
            GameLauncher.dailyModeCards(this, backend)
        } catch (_: Exception) {
            emptyList()
        }
        val modes = DailyPuzzle.modesFor(backend)
        bindDailyRow(
            binding.dailyEasyRow, binding.dailyEasyMode, binding.dailyEasyStreak,
            binding.dailyEasyStatus, binding.dailyEasyPlay, binding.dailyEasyPractice,
            backend, DailyPuzzle.Mode.EASY,
            cards.firstOrNull { it.mode == DailyPuzzle.Mode.EASY }?.presetTitle,
            modes.firstOrNull { it.first == DailyPuzzle.Mode.EASY }?.second,
            today,
        )
        val hasHard = modes.any { it.first == DailyPuzzle.Mode.HARD }
        binding.dailyHardRow.visibility = if (hasHard) View.VISIBLE else View.GONE
        binding.dailyDivider.visibility = if (hasHard) View.VISIBLE else View.GONE
        if (hasHard) {
            bindDailyRow(
                binding.dailyHardRow, binding.dailyHardMode, binding.dailyHardStreak,
                binding.dailyHardStatus, binding.dailyHardPlay, binding.dailyHardPractice,
                backend, DailyPuzzle.Mode.HARD,
                cards.firstOrNull { it.mode == DailyPuzzle.Mode.HARD }?.presetTitle,
                modes.firstOrNull { it.first == DailyPuzzle.Mode.HARD }?.second,
                today,
            )
        }
    }

    private fun bindDailyRow(
        row: View,
        modeView: TextView,
        streakView: TextView,
        statusView: TextView,
        playButton: Button,
        practiceButton: Button,
        backend: BackendName,
        mode: DailyPuzzle.Mode,
        presetTitle: String?,
        params: String?,
        today: String,
    ) {
        val modeLabel = getString(
            if (mode == DailyPuzzle.Mode.HARD) R.string.daily_hard else R.string.daily_easy,
        )
        modeView.text = listOfNotNull(modeLabel, presetTitle).joinToString(" · ")
        val streak = DailyPuzzle.streak(this, mode)
        val longest = DailyPuzzle.longestStreak(this, mode)
        // Round 25 merged streak and status into one line to save
        // space; round 27 splits them again at Fernando's call —
        // the solved state gets its own line. What survives from
        // round 25: the solved wording drops "today"
        // (stats_solved_in, the Stats page's string), and "Best"
        // shows only when it beats the current streak — an equal
        // best just repeats the number.
        var streakText = if (streak > 0) getString(R.string.daily_streak, streak)
        else getString(R.string.daily_no_streak)
        if (longest > streak) {
            // Web parity (2026-12-01): in portrait the narrow daily
            // columns put "Best N" on its own line — with double-digit
            // streaks the single line ran into the centre divider.
            // The wide shell (560dp and up, the sidebar layout) keeps
            // the one-line form — the same width rule the layouts
            // switch on.
            val separator = if (TabBar.isWideShell(resources)) " · " else "\n"
            streakText += separator + getString(R.string.dashboard_best_streak, longest)
        }
        streakView.text = streakText
        val doneMillis = DailyPuzzle.completionTime(this, today, mode)
        val statusText = when {
            doneMillis != null ->
                getString(R.string.stats_solved_in, DailyPuzzle.formatTime(doneMillis))
            DailyPuzzle.hasResumableAttempt(this, today, mode) ->
                // Web parity (2026-12-01): an in-progress daily shows
                // the bare elapsed time, like the Continue cards — no
                // "In progress" words. Falls back to them when no
                // timer was ever saved for the attempt.
                timeInText(DailyPuzzle.attemptTimer(this, today, mode))
                    ?: getString(R.string.stats_in_progress)
            else -> getString(R.string.daily_not_solved)
        }
        statusView.text = statusText
        // Round 1 fixes, round 12: the button itself names the state —
        // Play on a fresh daily, Continue on an attempt in progress,
        // Replay once it is solved (it stays, so a solved board can
        // be replayed for a better time on the same preset). The row's
        // spoken summary uses the same word, so the two never disagree.
        val action = when {
            doneMillis != null -> getString(R.string.daily_replay)
            DailyPuzzle.hasResumableAttempt(this, today, mode) ->
                getString(R.string.daily_continue)
            else -> getString(R.string.play)
        }
        row.contentDescription = listOf(
            backend.displayName,
            modeView.text.toString(),
            streakView.text.toString(),
            statusText,
            action,
        ).joinToString(", ")
        row.setOnClickListener {
            GameLauncher.launchDaily(this, today, mode, params, GamePlay.ORIGIN_DASHBOARD)
        }
        // Play + Practice buttons (Round 1 fixes, round 11): the
        // Dailies tab is gone, so the rows carry both ways in. Play
        // is the attempt, same as tapping the row; Practice is the
        // same board as an ordinary game (launchPractice, exactly
        // like the dialog's Practice button), nothing recorded.
        // Each button speaks its mode, so TalkBack never leaves a
        // bare "Play" or "Practice" without Easy/Hard context.
        // The Play button's visible text is the state word from
        // above (round 12), not a fixed "Play".
        playButton.text = action
        playButton.contentDescription = "$action $modeLabel daily"
        playButton.setOnClickListener {
            GameLauncher.launchDaily(this, today, mode, params, GamePlay.ORIGIN_DASHBOARD)
        }
        practiceButton.contentDescription =
            getString(R.string.daily_practice) + " " + modeLabel + " daily"
        practiceButton.visibility = if (params != null) View.VISIBLE else View.GONE
        practiceButton.setOnClickListener {
            params?.let { GameLauncher.launchPractice(this, backend, it) }
        }
    }



    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics,
        ).roundToInt()

    /**
     * Dashboard welcome (v0.8.0, Round 1 fixes round 8): a one-shot
     * dialog on first launch, orienting a new user on the home screen.
     * The chooser's first-run hint lives in GameChooser.onCreate, which
     * returns early on the dashboard routing — so on a fresh install
     * it only ever fired on the first Games visit, never on the
     * dashboard. This is the dashboard's own welcome, with its own
     * seen flag in the same dedicated "first_run" prefs file (same
     * backup-safe precedent as the chooser hint: the flag is purely
     * local, export never reads this file). Separate flag, so the
     * chooser hint still fires on first Games visit with its own copy.
     * The flag is written before the dialog shows, so it can never
     * appear twice even if the process dies with it on screen.
     * Copy was builder-composed until Nov 30, 2026, when Fernando
     * rewrote both welcome messages in his own words.
     */
    private fun maybeShowDashboardWelcome() {
        val hintPrefs = getSharedPreferences(FIRST_RUN_PREFS_NAME, MODE_PRIVATE)
        if (hintPrefs.getBoolean(DASHBOARD_WELCOME_SEEN_KEY, false)) return
        hintPrefs.edit { putBoolean(DASHBOARD_WELCOME_SEEN_KEY, true) }
        AlertDialog.Builder(this)
            .setTitle(R.string.first_run_hint_title)
            .setMessage(R.string.dashboard_welcome_message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /**
     * One-time cleanup for the 2026-11-30 layout-test build: it
     * seeded the Continue zone with placeholder boards (the string
     * below) so the dashboard's longest name + preset text could be
     * checked on device. Drop any slot still holding a placeholder,
     * with its dashboard keys, so the fake entries do not linger.
     * Real boards are never this string, so this is a no-op once
     * the seeded slots are gone.
     */
    private fun clearLayoutTestSeeds() {
        val state = getSharedPreferences(STATE_PREFS_NAME, MODE_PRIVATE)
        val seededSlots = state.all.entries
            .filter { (key, value) ->
                key.startsWith(PrefsConstants.SAVED_GAME_PREFIX) &&
                    value == "LAYOUT_TEST_PLACEHOLDER"
            }
            .map { it.key.removePrefix(PrefsConstants.SAVED_GAME_PREFIX) }
        if (seededSlots.isEmpty()) return
        state.edit {
            for (slot in seededSlots) {
                remove(PrefsConstants.SAVED_GAME_PREFIX + slot)
                remove(PrefsConstants.SAVED_PARAMS_PREFIX + slot)
                remove(PrefsConstants.SAVED_TIMER_PREFIX + slot)
                remove(PrefsConstants.SAVED_LAST_PLAYED_PREFIX + slot)
            }
        }
    }

    companion object {
        private const val FIRST_RUN_PREFS_NAME = "first_run"
        private const val DASHBOARD_WELCOME_SEEN_KEY = "dashboard_welcome_seen"
    }
}
