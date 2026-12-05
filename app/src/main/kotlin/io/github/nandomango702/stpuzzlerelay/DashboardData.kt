package io.github.nandomango702.stpuzzlerelay

import io.github.nandomango702.stpuzzlerelay.config.PrefsConstants

/**
 * Pure dashboard logic (v0.8.0 Round 1): the status-bar numbers, the
 * Continue-zone selection and ordering, and the playlist progress
 * lines. No Android imports: the activity adapts SharedPreferences
 * into the plain maps and lists below, and the standalone harness
 * compiles this file directly (JUnit mirror: DashboardDataTest).
 *
 * The data behind it is written at save/solve time (see GamePlay):
 * every board save also stores its preset params and a last-played
 * stamp per slot, every legit solve also bumps a per-day count and
 * best, and every daily attempt records its own last-played stamp.
 * Boards saved before this build lack the new keys: params fall
 * back to the remembered preset, last-played falls back to 0 (which
 * sorts those boards after every stamped one, instead of dropping
 * them from Continue).
 */
object DashboardData {

    /** "4 solves today" and the fastest of them, if any solved today. */
    data class TodayStats(val solvesToday: Int, val bestTimeTodayMs: Long?)

    /** Where an in-progress board comes from, for the context label. */
    sealed interface OngoingContext {
        /** Ordinary play (no label). */
        data object General : OngoingContext

        /** A board inside a playlist run. */
        data class Playlist(val name: String) : OngoingContext

        /** An in-progress daily attempt. */
        data class Daily(val date: String, val hard: Boolean) : OngoingContext
    }

    /** One board the dashboard can resume. */
    data class OngoingGame(
        val backend: String,
        val params: String?,
        val timerMs: Long,
        val lastPlayedMs: Long,
        val context: OngoingContext,
    )

    /** A resumable daily attempt, as the activity reads it from DailyPuzzle. */
    data class DailyAttempt(
        val backend: String,
        val params: String?,
        val hard: Boolean,
        val date: String,
        val timerMs: Long,
        val lastPlayedMs: Long,
    )

    /** One in-progress playlist, for its dashboard row. */
    data class PlaylistProgress(
        val name: String,
        val nextBackend: String,
        val position: Int,
        val total: Int,
    )

    /** State-store key for a slot's preset params. */
    fun savedParamsKey(slot: String): String =
        PrefsConstants.SAVED_PARAMS_PREFIX + slot

    /** State-store key for a slot's last-played stamp (epoch ms). */
    fun savedLastPlayedKey(slot: String): String =
        PrefsConstants.SAVED_LAST_PLAYED_PREFIX + slot

    /** State-store key for how many legit solves happened on [date]. */
    fun solveDayCountKey(date: String): String =
        PrefsConstants.SOLVE_DAY_COUNT_PREFIX + date

    /** State-store key for the fastest legit solve on [date]. */
    fun solveDayBestKey(date: String): String =
        PrefsConstants.SOLVE_DAY_BEST_PREFIX + date

    /** Today's status-bar numbers from the state store. */
    fun todayStats(state: Map<String, Long>, today: String): TodayStats {
        val solves = state[solveDayCountKey(today)]?.toInt() ?: 0
        val best = state[solveDayBestKey(today)]?.takeIf { it >= 0 }
        return TodayStats(solves, best)
    }

    /**
     * Every resumable board, most recently played first. The hero is
     * element zero; the rest are the horizontal row. Completed slots
     * (a solved board waiting for a fresh deal) are not in progress
     * and are left out. A slot key is "<backend>" for general play or
     * "<backend>|pl|<playlist name>" for a playlist board.
     */
    fun collectOngoing(
        state: Map<String, Any?>,
        dailyAttempts: List<DailyAttempt>,
    ): List<OngoingGame> {
        val games = mutableListOf<OngoingGame>()
        for ((key, value) in state) {
            if (!key.startsWith(PrefsConstants.SAVED_GAME_PREFIX)) continue
            if (value !is String) continue
            val slot = key.removePrefix(PrefsConstants.SAVED_GAME_PREFIX)
            if (state[PrefsConstants.SAVED_COMPLETED_PREFIX + slot] == true) continue
            val sep = slot.indexOf("|pl|")
            val (backend, context) = if (sep >= 0) {
                slot.substring(0, sep) to
                    OngoingContext.Playlist(slot.substring(sep + 4))
            } else {
                slot to OngoingContext.General
            }
            val params = state[savedParamsKey(slot)] as? String
                ?: if (context is OngoingContext.General) {
                    state[PrefsConstants.LAST_PARAMS_PREFIX + backend] as? String
                } else {
                    null
                }
            games.add(
                OngoingGame(
                    backend = backend,
                    params = params,
                    timerMs = (state[PrefsConstants.SAVED_TIMER_PREFIX + slot] as? Long) ?: -1,
                    lastPlayedMs = (state[savedLastPlayedKey(slot)] as? Long) ?: 0,
                    context = context,
                )
            )
        }
        for (attempt in dailyAttempts) {
            games.add(
                OngoingGame(
                    backend = attempt.backend,
                    params = attempt.params,
                    timerMs = attempt.timerMs,
                    lastPlayedMs = attempt.lastPlayedMs,
                    context = OngoingContext.Daily(attempt.date, attempt.hard),
                )
            )
        }
        // One game, one row: the same backend can hold two in-progress
        // boards (a general save and a playlist save of the same preset),
        // which put the hero game first in the rail too. Keep the most
        // recently played entry per backend.
        val deduped = games
            .groupBy { it.backend }
            .values
            .map { entries -> entries.maxByOrNull { it.lastPlayedMs }!! }
        return deduped.sortedWith(
            compareByDescending<OngoingGame> { it.lastPlayedMs }
                .thenBy { it.backend }
                .thenBy { (it.context as? OngoingContext.Playlist)?.name ?: "" },
        )
    }

    /** Progress line for one playlist, or null when it has no run. */
    fun playlistProgress(
        name: String,
        sessionGames: List<String>?,
        sessionIndex: Int,
    ): PlaylistProgress? {
        if (sessionGames.isNullOrEmpty()) return null
        if (sessionIndex !in sessionGames.indices) return null
        return PlaylistProgress(
            name = name,
            nextBackend = sessionGames[sessionIndex],
            position = sessionIndex + 1,
            total = sessionGames.size,
        )
    }

    /** Milliseconds as mm:ss or h:mm:ss, matching the solve timer. */
    fun formatTimeMs(millis: Long): String {
        val totalSeconds = millis / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
        else "%02d:%02d".format(minutes, seconds)
    }
}
