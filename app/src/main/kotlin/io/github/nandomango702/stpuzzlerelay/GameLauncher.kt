package io.github.nandomango702.stpuzzlerelay

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.Toast
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.github.nandomango702.stpuzzlerelay.backend.BackendName
import io.github.nandomango702.stpuzzlerelay.backend.GameEngineImpl
import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants.STATE_PREFS_NAME
import io.github.nandomango702.stpuzzlerelay.daily.DailyPuzzle
import kotlin.random.Random

/**
 * The game-launch flows, shared by the chooser and the dashboard
 * (v0.8.0 Round 1): Random deals, daily and practice launches, plain
 * backend launches, and playlist launches. Extracted verbatim from
 * GameChooser, which keeps its tile building. Every function takes
 * a Context and starts GamePlay from it, so both home screens deal
 * exactly the same games.
 */
object GameLauncher {

    /** Launches [backend] as an ordinary game (resumes a saved board when one exists). */
    fun launchBackend(context: Context, backend: BackendName, origin: String? = null) {
        context.startActivity(Intent(context, GamePlay::class.java).apply {
            data = Uri.fromParts(GamePlay.OUR_SCHEME, backend.toString(), null)
            origin?.let { putExtra(GamePlay.EXTRA_ORIGIN, it) }
        })
    }

    /** Launches a daily attempt (or replay) for [date] in [mode]. */
    fun launchDaily(
        context: Context,
        date: String,
        mode: DailyPuzzle.Mode,
        params: String?,
        origin: String? = null,
    ) {
        val backend = DailyPuzzle.backendForDate(context, date)
        context.startActivity(Intent(context, GamePlay::class.java).apply {
            data = Uri.fromParts(GamePlay.OUR_SCHEME, backend.toString(), null)
            putExtra(GamePlay.EXTRA_DAILY_DATE, date)
            putExtra(GamePlay.EXTRA_DAILY_MODE, mode.name.lowercase())
            params?.let { putExtra(GamePlay.EXTRA_DAILY_PARAMS, it) }
            // The launching screen names itself as the origin, so
            // the game's "Other game" exit lands back there (round
            // 26: the daily pop-up that used to intercept the exit
            // is gone).
            origin?.let { putExtra(GamePlay.EXTRA_ORIGIN, it) }
        })
    }

    /**
     * Launches [params] as an ordinary game (not a daily): Show-solution
     * available, nothing recorded. Uses the params-URI launch path, exactly
     * as if the preset had been picked from the in-game type menu — except
     * the params are raw (no orientation tweak), so the practice game is
     * the exact shape the daily serves.
     */
    fun launchPractice(context: Context, backend: BackendName, params: String) {
        context.startActivity(Intent(context, GamePlay::class.java).apply {
            data = Uri.fromParts(GamePlay.OUR_SCHEME, "$backend:$params", null)
        })
    }

    /** Starts GamePlay inside the named playlist at the given position of the given order. */
    fun launchPlaylistGame(
        context: Context,
        name: String,
        order: List<String>,
        index: Int,
        fresh: Boolean,
        origin: String? = null,
    ) {
        val backend = BackendName.byLowerCase(order.getOrNull(index)) ?: return
        context.startActivity(Intent(context, GamePlay::class.java).apply {
            data = Uri.fromParts(GamePlay.OUR_SCHEME, backend.toString(), null)
            putExtra(GamePlay.EXTRA_PLAYLIST_NAME, name)
            putStringArrayListExtra(GamePlay.EXTRA_PLAYLIST_GAMES, ArrayList(order))
            putExtra(GamePlay.EXTRA_PLAYLIST_INDEX, index)
            putExtra(GamePlay.EXTRA_PLAYLIST_FRESH, fresh)
            origin?.let { putExtra(GamePlay.EXTRA_ORIGIN, it) }
        })
    }

    /** Launches a uniformly random puzzle from the given pool, with a uniformly random preset of it. */
    fun launchRandom(context: Context, pool: Collection<BackendName>) {
        launchRandomForBackend(context, pool.random())
    }

    /**
     * The per-puzzle half of [launchRandom]: a uniformly random preset
     * of [backend], or a plain no-params launch when it has none.
     */
    fun launchRandomForBackend(context: Context, backend: BackendName) {
        val params = presetsFor(backend).randomOrNull()
        if (params != null) {
            launchRandomPreset(context, backend, params)
        } else {
            launchBackend(context, backend)
        }
    }

    /** Launches [backend] with [params] as an ordinary game (fresh, records normally). */
    fun launchRandomPreset(context: Context, backend: BackendName, params: String) {
        context.startActivity(Intent(context, GamePlay::class.java).apply {
            data = Uri.fromParts(GamePlay.OUR_SCHEME, "$backend:$params", null)
        })
    }

    /**
     * Launches a random unsolved preset: a random puzzle from [pool]
     * that still has unsolved presets, then a random unsolved preset of
     * it. Puzzle-first, so each puzzle is equally likely. When nothing
     * in the pool is unsolved, [emptyMessage] is toasted instead.
     */
    fun launchRandomUnsolved(context: Context, pool: Collection<BackendName>, emptyMessage: Int) {
        val unsolvedByBackend = pool.associateWith { unsolvedPresets(context, it) }
            .filterValues { it.isNotEmpty() }
        if (unsolvedByBackend.isEmpty()) {
            Toast.makeText(context, emptyMessage, Toast.LENGTH_LONG).show()
        } else {
            val (backend, presets) = unsolvedByBackend.entries.random()
            launchRandomPreset(context, backend, presets.random())
        }
    }

    /**
     * "From favorites": a random starred puzzle, then — when that
     * puzzle has favorite presets — a random one of those. A picked
     * puzzle with no favorite presets deals exactly as Random always has.
     */
    fun launchRandomFavorite(context: Context) {
        val starred = BackendName.all.filter { GameChooser.isStarred(context, it) }
        if (starred.isEmpty()) {
            Toast.makeText(context, R.string.random_no_favorites, Toast.LENGTH_LONG).show()
            return
        }
        val backend = starred.random()
        val dealt = FavoriteRandom.favoriteDeal(
            allPresetsFor(backend), favoritePresetsFor(context, backend),
        ) { bound -> Random.nextInt(bound) }
        if (dealt != null) {
            launchRandomPreset(context, backend, dealt)
        } else {
            launchRandomForBackend(context, backend)
        }
    }

    /**
     * "From favorites" (unsolved): the cascade (Fernando's decisions,
     * 2026-11-24). Tier 1 deals an unsolved favorite preset from a
     * starred puzzle that has one; tier 2, an unsolved top-level preset
     * from a starred puzzle that has one; tier 3, an unsolved nested
     * preset, only once no starred puzzle has anything higher left.
     */
    fun launchRandomFavoriteUnsolved(context: Context) {
        val starred = BackendName.all.filter { GameChooser.isStarred(context, it) }
        if (starred.isEmpty()) {
            Toast.makeText(context, R.string.random_no_favorites, Toast.LENGTH_LONG).show()
            return
        }
        val pools = starred.map { backend ->
            val favorites = favoritePresetsFor(context, backend)
            FavoriteRandom.GamePools(
                unsolvedFavorites = allPresetsFor(backend)
                    .filter { it in favorites && !hasBest(context, backend, it) },
                unsolvedTopLevel = unsolvedPresets(context, backend),
                unsolvedNested = nestedPresetsFor(backend)
                    .filter { !hasBest(context, backend, it) },
            )
        }
        val deal = FavoriteRandom.unsolvedCascadeDeal(pools) { bound ->
            Random.nextInt(bound)
        }
        if (deal == null) {
            Toast.makeText(
                context, R.string.random_favorites_unsolved_none, Toast.LENGTH_LONG,
            ).show()
            return
        }
        launchRandomPreset(context, starred[deal.gameIndex], deal.params)
    }

    /** The Random picker's four options, as a popup anchored to [anchor]. */
    fun showRandomPopup(context: Context, anchor: View) {
        PopupMenu(context, anchor).apply {
            setForceShowIcon(true)
            menuInflater.inflate(R.menu.popup_random, menu)
            setOnMenuItemClickListener { handleRandomItem(context, it.itemId) }
        }.show()
    }

    private fun handleRandomItem(context: Context, itemId: Int): Boolean {
        when (itemId) {
            R.id.random_all -> launchRandom(context, BackendName.all)
            R.id.random_favorites -> launchRandomFavorite(context)
            R.id.random_all_unsolved -> launchRandomUnsolved(
                context, BackendName.all, R.string.random_all_unsolved_none,
            )
            R.id.random_favorites_unsolved -> launchRandomFavoriteUnsolved(context)
            else -> return false
        }
        return true
    }

    data class DailyCard(
        val mode: DailyPuzzle.Mode,
        val presetTitle: String,
        val params: String,
    )

    /** Easy + Hard cards for [backend]; a single Easy card when only one preset exists. */
    fun dailyModeCards(context: Context, backend: BackendName): List<DailyCard> {
        val topPresets = GameEngineImpl.getPresetsForBackend(backend)
            .filter { it.params != null }
        // Easy is the FIRST preset, not the engine default: some games
        // default to a mid-list variant (Magnets' engine default is its
        // third preset — 6x5 Tricky with strip clues), which made the
        // daily's "Easy" a harder board than the label promised
        // (Fernando, 2026-10-29). Preset-less games fall back to the
        // engine default.
        val easyEntry = topPresets.firstOrNull()
        val easyParams = easyEntry?.params ?: GameEngineImpl.getDefaultParams(backend)
        val easy = DailyCard(
            DailyPuzzle.Mode.EASY,
            easyEntry?.title ?: context.getString(R.string.daily_easy),
            easyParams,
        )
        val hardParams = topPresets.lastOrNull()?.params
        if (hardParams == null || hardParams == easyParams) return listOf(easy)
        return listOf(
            easy,
            DailyCard(DailyPuzzle.Mode.HARD, topPresets.last().title, hardParams),
        )
    }

    /**
     * Playable presets for [backend]: its top-level preset params, or
     * the default params alone when it has no top-level presets
     * (single-preset puzzles). Same definition as the stats screen's
     * per-puzzle tab. Empty when the preset bridge fails. Cached:
     * preset lists never change at runtime.
     */
    private val presetsCache = mutableMapOf<BackendName, List<String>>()

    fun presetsFor(backend: BackendName): List<String> =
        presetsCache.getOrPut(backend) {
            try {
                val presets = GameEngineImpl.getPresetsForBackend(backend)
                    .filter { it.params != null }.map { it.params!! }
                if (presets.isNotEmpty()) presets
                else listOfNotNull(GameEngineImpl.getDefaultParams(backend))
            } catch (e: Exception) {
                emptyList()
            }
        }

    /**
     * Every preset of [backend] across its full preset tree — the
     * enumeration the stats screen uses (PresetTree.flatten), so
     * nested "Bonus" presets are included. Empty when the preset
     * bridge fails. Cached alongside [presetsFor].
     */
    private val allPresetsCache = mutableMapOf<BackendName, List<String>>()

    fun allPresetsFor(backend: BackendName): List<String> =
        allPresetsCache.getOrPut(backend) {
            try {
                PresetTree.flatten(
                    GameEngineImpl.getPresetsForBackend(backend).toList(),
                ).mapNotNull { it.params }
            } catch (e: Exception) {
                emptyList()
            }
        }

    /** [backend]'s favorite presets (full tree), by preset identity. */
    fun favoritePresetsFor(context: Context, backend: BackendName): Set<String> {
        val state = context.getSharedPreferences(STATE_PREFS_NAME, Context.MODE_PRIVATE)
        return allPresetsFor(backend)
            .filter { state.getBoolean(GamePlay.favoriteKeyFor(backend, it), false) }
            .toSet()
    }

    /**
     * [backend]'s nested ("Bonus") presets — every preset under a
     * submenu, in menu order. Empty when the preset bridge fails.
     * Cached alongside [allPresetsFor].
     */
    private val nestedPresetsCache = mutableMapOf<BackendName, List<String>>()

    fun nestedPresetsFor(backend: BackendName): List<String> =
        nestedPresetsCache.getOrPut(backend) {
            try {
                PresetTree.partition(
                    GameEngineImpl.getPresetsForBackend(backend).toList(),
                ).second.mapNotNull { it.params }
            } catch (e: Exception) {
                emptyList()
            }
        }

    /** Whether [backend]'s [params] preset has a legit best (i.e. is solved). */
    fun hasBest(context: Context, backend: BackendName, params: String): Boolean {
        val state = context.getSharedPreferences(STATE_PREFS_NAME, Context.MODE_PRIVATE)
        return state.getLong(GamePlay.bestTimeKeyFor(backend, params), -1) >= 0
    }

    /** [backend]'s presets with no best yet — the 100% chase pool. */
    fun unsolvedPresets(context: Context, backend: BackendName): List<String> =
        presetsFor(backend).filter { !hasBest(context, backend, it) }

    /**
     * A preset's human title (e.g. "9 × 9"), for the Continue rows.
     * Looks the params up in the preset tree first; falls back to the
     * params string itself with "x" read as "×", so a preset the bridge
     * cannot enumerate still shows a size instead of a blank.
     */
    fun presetTitleFor(backend: BackendName, params: String?): String? {
        if (params == null) return null
        try {
            GameEngineImpl.getPresetsForBackend(backend)
                .filter { it.params != null }
                .firstOrNull { it.params == params }
                ?.let { return it.title }
        } catch (_: Exception) {
        }
        return params.replace("x", " × ")
    }
}
