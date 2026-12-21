package com.sona.player.data.model

import android.net.Uri

data class Artist(
    val name: String,
    val songCount: Int,
    val albumCount: Int,
    val albumArtUri: Uri? = null
)
