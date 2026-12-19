package com.sona.player.ui.main

import com.sona.player.analysis.LibraryAnalysisState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MainViewModelAnalysisThrottleTest {
    @Test
    fun ignoresTitleEtaAndWaitingChangesWhileRunning() {
        val base = LibraryAnalysisState(running = true, total = 100, completed = 10, title = "A", etaMillis = 5000L, waitingForPlayback = false)
        val updated = base.copy(title = "B", etaMillis = 4000L, waitingForPlayback = true, completed = 24)
        assertEquals(analysisRefreshKey(base), analysisRefreshKey(updated))
    }

    @Test
    fun advancesEvery25CompletedTracksWhileRunning() {
        val before = LibraryAnalysisState(running = true, total = 100, completed = 24)
        val atThreshold = LibraryAnalysisState(running = true, total = 100, completed = 25)
        assertNotEquals(analysisRefreshKey(before), analysisRefreshKey(atThreshold))
    }

    @Test
    fun alwaysChangesWhenAnalysisFinishes() {
        val runningLow = LibraryAnalysisState(running = true, total = 10, completed = 10)
        val finishedLow = runningLow.copy(running = false)
        assertNotEquals(analysisRefreshKey(runningLow), analysisRefreshKey(finishedLow))

        val runningAt25 = LibraryAnalysisState(running = true, total = 25, completed = 25)
        val finishedAt25 = runningAt25.copy(running = false)
        assertNotEquals(analysisRefreshKey(runningAt25), analysisRefreshKey(finishedAt25))
    }
}
