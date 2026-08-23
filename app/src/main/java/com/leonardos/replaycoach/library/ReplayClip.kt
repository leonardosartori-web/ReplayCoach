package com.leonardos.replaycoach.library

import android.net.Uri

data class ReplayClip(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val createdAtMs: Long,
    val width: Int,
    val height: Int,
)
