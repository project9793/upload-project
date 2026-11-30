package com.project9793.githubuploader.data

import android.net.Uri

/** One file chosen with the system file picker. */
data class PickedFile(
    val uri: Uri,
    val name: String,
    val size: Long
)
