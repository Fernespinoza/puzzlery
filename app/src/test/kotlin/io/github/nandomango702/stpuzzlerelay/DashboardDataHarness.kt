package io.github.nandomango702.stpuzzlerelay

import kotlin.system.exitProcess

/**
 * Standalone assertion harness for the dashboard's pure logic
 * ([DashboardData]): today's status numbers, the Continue-zone
 * selection and ordering (including completed-slot exclusion,
 * playlist-slot parsing, daily-attempt merging, and the unstamped
 * fallback), playlist progress lines, and time formatting. JUnit is
 * unavailable in the offline build environment, so — like the
 * pinned-clues and Pattern-mode harnesses — the assertions run as a
 * plain main() compiled with the cached Kotlin compiler against the
 * real DashboardData.kt / PrefsConstants.kt. The same cases are
 * mirrored as JUnit tests in DashboardDataTest for networked
 * environments.
 */
private var failures = 0
private var checks = 0

private fun checkTrue(name: String, cond: Boolean) {
    checks++
    if (!cond) {
        failures++
        println("FAIL $name")
    } else {
        println("ok   $name")
    }
}

private fun checkEq(name: String, actual: Any?, expected: Any?) {
    checkTrue("$name (expected $expected, got $actual)", actual == expected)
}

fun main() {
    val d = DashboardData

    // --- Key builders ---
    checkEq("count key", d.solveDayCountKey("2026-11-27"), "solveDayCount_2026-11-27")
    checkEq("best key", d.solveDayBestKey("2026-11-27"), "solveDayBest_2026-11-27")
    checkEq("params key", d.savedParamsKey("solo"), "savedParams_solo")
    checkEq("last-played key", d.savedLastPlayedKey("mines|pl|Evenings"), "savedLastPlayed_mines|pl|Evenings")

    // --- todayStats ---
    checkEq(
        "empty state",
        d.todayStats(emptyMap(), "2026-11-27"),
        DashboardData.TodayStats(0, null),
    )
    checkEq(
        "today only (yesterday ignored)",
        d.todayStats(
            mapOf(
                "solveDayCount_2026-11-27" to 4L,
                "solveDayBest_2026-11-27" to 192000L,
                "solveDayCount_2026-11-26" to 9L,
                "solveDayBest_2026-11-26" to 60000L,
            ),
            "2026-11-27",
        ),
        DashboardData.TodayStats(4, 192000L),
    )
    checkEq(
        "solves but no best yet is impossible; best -1 reads as none",
        d.todayStats(
            mapOf("solveDayCount_2026-11-27" to 1L, "solveDayBest_2026-11-27" to -1L),
            "2026-11-27",
        ),
        DashboardData.TodayStats(1, null),
    )

    // --- formatTimeMs ---
    checkEq("0ms", d.formatTimeMs(0), "00:00")
    checkEq("3:12", d.formatTimeMs(192000), "03:12")
    checkEq("59s", d.formatTimeMs(59000), "00:59")
    checkEq("1h", d.formatTimeMs(3661000), "1:01:01")

    // --- collectOngoing: empty ---
    checkEq("no boards", d.collectOngoing(emptyMap(), emptyList<DashboardData.DailyAttempt>()), emptyList<DashboardData.OngoingGame>())

    // --- collectOngoing: one general slot, params + timer + stamp ---
    val one = d.collectOngoing(
        mapOf(
            "savedGame_solo" to "board",
            "savedParams_solo" to "9x9",
            "savedTimer_solo" to 360000L,
            "savedLastPlayed_solo" to 1000L,
        ),
        emptyList<DashboardData.DailyAttempt>(),
    )
    checkEq("one board count", one.size, 1)
    checkEq("one board backend", one[0].backend, "solo")
    checkEq("one board params", one[0].params, "9x9")
    checkEq("one board timer", one[0].timerMs, 360000L)
    checkEq("one board context", one[0].context, DashboardData.OngoingContext.General)

    // --- collectOngoing: completed slot excluded ---
    checkEq(
        "completed slot excluded",
        d.collectOngoing(
            mapOf(
                "savedGame_loopy" to "board",
                "savedCompleted_loopy" to true,
                "savedLastPlayed_loopy" to 9999L,
            ),
            emptyList<DashboardData.DailyAttempt>(),
        ),
        emptyList<DashboardData.OngoingGame>(),
    )

    // --- collectOngoing: playlist slot parses, params fall back to null ---
    val pl = d.collectOngoing(
        mapOf(
            "savedGame_mines|pl|Evenings" to "board",
            "savedTimer_mines|pl|Evenings" to 120000L,
            "savedLastPlayed_mines|pl|Evenings" to 2000L,
        ),
        emptyList<DashboardData.DailyAttempt>(),
    )
    checkEq("playlist board count", pl.size, 1)
    checkEq("playlist backend", pl[0].backend, "mines")
    checkEq("playlist context", pl[0].context, DashboardData.OngoingContext.Playlist("Evenings"))
    checkEq("playlist params null without stamp", pl[0].params, null)

    // --- collectOngoing: general slot without a params stamp falls back to last params ---
    val fb = d.collectOngoing(
        mapOf(
            "savedGame_pattern" to "board",
            "last_params_pattern" to "10x10",
            "savedLastPlayed_pattern" to 500L,
        ),
        emptyList<DashboardData.DailyAttempt>(),
    )
    checkEq("fallback params", fb[0].params, "10x10")

    // --- collectOngoing: ordering is most-recent-first, unstamped sorts last ---
    val ordered = d.collectOngoing(
        mapOf(
            "savedGame_solo" to "b",
            "savedLastPlayed_solo" to 100L,
            "savedGame_loopy" to "b",
            "savedLastPlayed_loopy" to 300L,
            "savedGame_mines" to "b",
            // no stamp: sorts after every stamped board
        ),
        listOf(
            DashboardData.DailyAttempt(
                backend = "pattern", params = "10x10", hard = true,
                date = "2026-11-27", timerMs = 360000L, lastPlayedMs = 200L,
            ),
        ),
    )
    checkEq(
        "order is loopy, daily, solo, mines",
        ordered.map { it.backend },
        listOf("loopy", "pattern", "solo", "mines"),
    )
    checkEq("daily context", ordered[1].context, DashboardData.OngoingContext.Daily("2026-11-27", true))
    checkEq("unstamped timer is -1", ordered[3].timerMs, -1L)

    // --- collectOngoing: one row per game — a general save and a
    // playlist save of the same backend collapse to the newer one ---
    val deduped = d.collectOngoing(
        mapOf(
            "savedGame_loopy" to "b",
            "savedParams_loopy" to "6x6",
            "savedLastPlayed_loopy" to 100L,
            "savedGame_loopy|pl|Faves" to "b",
            "savedParams_loopy|pl|Faves" to "6x6",
            "savedLastPlayed_loopy|pl|Faves" to 300L,
        ),
        emptyList<DashboardData.DailyAttempt>(),
    )
    checkEq("dedup keeps one loopy", deduped.size, 1)
    checkEq("dedup keeps the newer entry", deduped[0].context, DashboardData.OngoingContext.Playlist("Faves"))

    // --- playlistProgress ---
    checkEq("no session", d.playlistProgress("Evenings", null, 0), null)
    checkEq("empty session", d.playlistProgress("Evenings", emptyList(), 0), null)
    checkEq("index out of range", d.playlistProgress("Evenings", listOf("loopy", "mines"), 2), null)
    checkEq(
        "mid-run progress",
        d.playlistProgress("Evenings", listOf("solo", "loopy", "mines"), 1),
        DashboardData.PlaylistProgress("Evenings", "loopy", 2, 3),
    )
    checkEq(
        "first game",
        d.playlistProgress("Quick", listOf("mines", "solo"), 0),
        DashboardData.PlaylistProgress("Quick", "mines", 1, 2),
    )

    println("checks=$checks failures=$failures")
    if (failures > 0) exitProcess(1)
}
