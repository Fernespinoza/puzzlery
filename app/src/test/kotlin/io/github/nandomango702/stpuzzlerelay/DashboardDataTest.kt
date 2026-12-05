package io.github.nandomango702.stpuzzlerelay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JUnit mirror of DashboardDataHarness (same cases, for networked
 * environments — JUnit/Mockito are not in the offline cache, so the
 * harness is the executable evidence here).
 */
class DashboardDataTest {

    private val d = DashboardData

    @Test
    fun keyBuilders() {
        assertEquals("solveDayCount_2026-11-27", d.solveDayCountKey("2026-11-27"))
        assertEquals("solveDayBest_2026-11-27", d.solveDayBestKey("2026-11-27"))
        assertEquals("savedParams_solo", d.savedParamsKey("solo"))
        assertEquals("savedLastPlayed_mines|pl|Evenings", d.savedLastPlayedKey("mines|pl|Evenings"))
    }

    @Test
    fun todayStatsReadsTodayOnly() {
        assertEquals(
            DashboardData.TodayStats(0, null),
            d.todayStats(emptyMap(), "2026-11-27"),
        )
        assertEquals(
            DashboardData.TodayStats(4, 192000L),
            d.todayStats(
                mapOf(
                    "solveDayCount_2026-11-27" to 4L,
                    "solveDayBest_2026-11-27" to 192000L,
                    "solveDayCount_2026-11-26" to 9L,
                    "solveDayBest_2026-11-26" to 60000L,
                ),
                "2026-11-27",
            ),
        )
    }

    @Test
    fun formatTimeMs() {
        assertEquals("00:00", d.formatTimeMs(0))
        assertEquals("03:12", d.formatTimeMs(192000))
        assertEquals("1:01:01", d.formatTimeMs(3661000))
    }

    @Test
    fun collectOngoingSkipsCompletedAndOrdersByRecency() {
        val ordered = d.collectOngoing(
            mapOf(
                "savedGame_solo" to "b",
                "savedLastPlayed_solo" to 100L,
                "savedGame_loopy" to "b",
                "savedLastPlayed_loopy" to 300L,
                "savedGame_mines" to "b",
                "savedGame_pattern" to "b",
                "savedCompleted_pattern" to true,
                "savedLastPlayed_pattern" to 9999L,
            ),
            listOf(
                DashboardData.DailyAttempt(
                    backend = "pattern", params = "10x10", hard = true,
                    date = "2026-11-27", timerMs = 360000L, lastPlayedMs = 200L,
                ),
            ),
        )
        assertEquals(listOf("loopy", "pattern", "solo", "mines"), ordered.map { it.backend })
        assertEquals(
            DashboardData.OngoingContext.Daily("2026-11-27", true),
            ordered[1].context,
        )
        assertEquals(-1L, ordered[3].timerMs)
    }

    @Test
    fun collectOngoingParsesPlaylistSlot() {
        val pl = d.collectOngoing(
            mapOf(
                "savedGame_mines|pl|Evenings" to "b",
                "savedTimer_mines|pl|Evenings" to 120000L,
                "savedLastPlayed_mines|pl|Evenings" to 2000L,
            ),
            emptyList(),
        )
        assertEquals(1, pl.size)
        assertEquals("mines", pl[0].backend)
        assertEquals(DashboardData.OngoingContext.Playlist("Evenings"), pl[0].context)
        assertNull(pl[0].params)
    }

    @Test
    fun collectOngoingDedupsOneRowPerGame() {
        val deduped = d.collectOngoing(
            mapOf(
                "savedGame_loopy" to "b",
                "savedParams_loopy" to "6x6",
                "savedLastPlayed_loopy" to 100L,
                "savedGame_loopy|pl|Faves" to "b",
                "savedParams_loopy|pl|Faves" to "6x6",
                "savedLastPlayed_loopy|pl|Faves" to 300L,
            ),
            emptyList(),
        )
        assertEquals(1, deduped.size)
        assertEquals(DashboardData.OngoingContext.Playlist("Faves"), deduped[0].context)
    }

    @Test
    fun playlistProgress() {
        assertNull(d.playlistProgress("Evenings", null, 0))
        assertNull(d.playlistProgress("Evenings", listOf("loopy", "mines"), 2))
        assertEquals(
            DashboardData.PlaylistProgress("Evenings", "loopy", 2, 3),
            d.playlistProgress("Evenings", listOf("solo", "loopy", "mines"), 1),
        )
    }
}
