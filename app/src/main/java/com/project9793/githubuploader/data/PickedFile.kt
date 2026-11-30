package com.project9793.githubuploader.data

import android.net.Uri

/**
 * One file chosen with the system picker.
 *
 * [relativePath] is the path the file will get inside the repository:
 * for a single file it is just the file name, for a folder it is the
 * path inside that folder (for example "app/src/main/AndroidManifest.xml").
 */
data class PickedFile(
    val uri: Uri,
    val name: String,
    val relativePath: String,
    val size: Long
)
