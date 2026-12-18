package com.sona.player.data.model

import com.sona.player.automix.AutomixMode

data class Playlist(
    val id: Long,
    val name: String,
    val trackCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val smartType: String? = null,
    val seedSongId: Long? = null,
    val automixMode: String? = null,
    val transitionDurationSec: Int? = null
) {
    val isSmart: Boolean get() = !smartType.isNullOrEmpty()
    val parsedAutomixMode: AutomixMode?
        get() = automixMode?.let { runCatching { AutomixMode.valueOf(it) }.getOrNull() }
}
