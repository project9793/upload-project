package com.project9793.githubuploader.ui

import androidx.lifecycle.ViewModel
import com.project9793.githubuploader.data.PickedFile

/**
 * Keeps the chosen files and the log across configuration changes (rotation, keyboard),
 * so the read permission granted by the picker stays usable.
 */
class UploadViewModel : ViewModel() {

    val files = mutableListOf<PickedFile>()
    val log = StringBuilder()

    fun addLog(line: String) {
        log.append(line).append('\n')
    }
}
