package com.example.kessokuwave.data

import android.net.Uri

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val folderPath: String,
    val uri: Uri,
    val durationMs: Long,
    val mimeType: String,
    val bitrate: Int
)

data class MusicFolder(
    val path: String,
    val name: String,
    val tracks: List<Track>
)