package com.sona.player.data.model

import androidx.annotation.StringRes
import com.sona.player.R
import com.sona.player.automix.TrackAnalysis

enum class SortOrder(@StringRes val displayNameRes: Int) {
    TITLE_ASC(R.string.sort_title_asc),
    TITLE_DESC(R.string.sort_title_desc),
    ARTIST_ASC(R.string.sort_artist_asc),
    ALBUM_ASC(R.string.sort_album_asc),
    YEAR_DESC(R.string.sort_year_desc),
    YEAR_ASC(R.string.sort_year_asc),
    TRACK_NUMBER_ASC(R.string.sort_track_number_asc),
    PLAY_COUNT_DESC(R.string.sort_play_count_desc),
    DATE_ADDED_DESC(R.string.sort_date_added_desc),
    DATE_ADDED_ASC(R.string.sort_date_added_asc),
    DURATION_DESC(R.string.sort_duration_desc),
    DURATION_ASC(R.string.sort_duration_asc),
    BPM_ASC(R.string.sort_bpm_asc),
    BPM_DESC(R.string.sort_bpm_desc),
    ENERGY_DESC(R.string.sort_energy_desc),
    RANDOM(R.string.sort_random)
}

enum class BpmFilter(@StringRes val labelRes: Int) {
    ALL(R.string.filter_all),
    CHILL_UNDER_100(R.string.filter_bpm_chill),
    MID_100_120(R.string.filter_bpm_mid),
    UPBEAT_120_135(R.string.filter_bpm_upbeat),
    FAST_OVER_135(R.string.filter_bpm_fast);

    fun matches(bpm: Float): Boolean = when (this) {
        ALL -> true
        CHILL_UNDER_100 -> bpm < 100f
        MID_100_120 -> bpm >= 100f && bpm < 120f
        UPBEAT_120_135 -> bpm >= 120f && bpm <= 135f
        FAST_OVER_135 -> bpm > 135f
    }
}

enum class EnergyFilter(@StringRes val labelRes: Int) {
    ALL(R.string.filter_all),
    LOW(R.string.filter_energy_low),
    MEDIUM(R.string.filter_energy_medium),
    HIGH(R.string.filter_energy_high);

    fun matches(energy: Float): Boolean = when (this) {
        ALL -> true
        LOW -> energy < 0.45f
        MEDIUM -> energy in 0.45f..0.70f
        HIGH -> energy > 0.70f
    }
}

data class LibraryTrackFilter(
    val bpm: BpmFilter = BpmFilter.ALL,
    val energy: EnergyFilter = EnergyFilter.ALL,
    val camelotKey: String? = null
) {
    val isActive: Boolean get() = bpm != BpmFilter.ALL || energy != EnergyFilter.ALL || camelotKey != null

    fun matches(analysis: TrackAnalysis?): Boolean {
        if (!isActive) return true
        if (analysis == null) return false
        if (bpm != BpmFilter.ALL) {
            if (!analysis.bpm.isFinite() || analysis.bpm <= 0f || !bpm.matches(analysis.bpm)) return false
        }
        if (energy != EnergyFilter.ALL) {
            if (!analysis.energy.isFinite() || !energy.matches(analysis.energy)) return false
        }
        if (camelotKey != null) {
            if (analysis.musicalKey?.camelotLabel != camelotKey) return false
        }
        return true
    }
}
