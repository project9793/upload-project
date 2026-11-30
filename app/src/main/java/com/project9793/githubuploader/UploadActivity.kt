package com.project9793.githubuploader

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Base64
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.project9793.githubuploader.data.GitHubApi
import com.project9793.githubuploader.data.PickedFile
import com.project9793.githubuploader.data.TokenStore
import com.project9793.githubuploader.databinding.ActivityUploadBinding
import com.project9793.githubuploader.ui.PendingFileAdapter
import com.project9793.githubuploader.ui.UploadViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Picks files from the device and commits them to the selected repository with the
 * GitHub "create or update file" endpoint. Every successful call is a push to the branch.
 */
class UploadActivity : AppCompatActivity() {

    private lateinit var binding: ActivityUploadBinding
    private lateinit var tokenStore: TokenStore
    private lateinit var fileAdapter: PendingFileAdapter
    private val viewModel: UploadViewModel by viewModels()

    private var owner: String = ""
    private var repoName: String = ""
    private var defaultBranch: String = "main"

    private val pickFiles =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNullOrEmpty()) return@registerForActivityResult
            var added = 0
            var tooLarge = 0
            for (uri in uris) {
                val meta = describe(uri)
                if (meta.size > MAX_BYTES) {
                    tooLarge++
                    continue
                }
                if (viewModel.files.any { it.uri == uri }) continue
                viewModel.files.add(PickedFile(uri, meta.name, meta.size))
                added++
            }
            if (tooLarge > 0) {
                toast(getString(R.string.file_too_large, PendingFileAdapter.formatSize(MAX_BYTES)))
            }
            if (added == 0 && tooLarge == 0) {
                toast(getString(R.string.upload_no_files))
            }
            refreshFileList()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityUploadBinding.inflate(layoutInflater)
        setContentView(binding.root)

        tokenStore = TokenStore(this)
        owner = intent.getStringExtra(EXTRA_OWNER).orEmpty()
        repoName = intent.getStringExtra(EXTRA_REPO).orEmpty()
        defaultBranch = intent.getStringExtra(EXTRA_BRANCH).orEmpty().ifBlank { "main" }
        val fullName = intent.getStringExtra(EXTRA_FULL_NAME).orEmpty()
            .ifBlank { owner + "/" + repoName }

        if (owner.isBlank() || repoName.isBlank()) {
            toast(getString(R.string.status_error, "Repository is missing."))
            finish()
            return
        }
        if (!tokenStore.isSignedIn) {
            toast(getString(R.string.token_missing))
            finish()
            return
        }

        binding.toolbarUpload.title = repoName
        binding.toolbarUpload.setNavigationOnClickListener { finish() }
        binding.tvRepoName.text = fullName
        binding.tvRepoMeta.text = getString(R.string.upload_repo_meta, defaultBranch)

        binding.etBranch.setText(defaultBranch)
        binding.etCommitMessage.setText(getString(R.string.default_commit_message))

        fileAdapter = PendingFileAdapter { file ->
            viewModel.files.remove(file)
            refreshFileList()
        }
        binding.rvPending.layoutManager = LinearLayoutManager(this)
        binding.rvPending.adapter = fileAdapter

        binding.btnPickFiles.setOnClickListener { pickFiles.launch(arrayOf("*/*")) }
        binding.btnUpload.setOnClickListener { startUpload() }

        binding.tvLog.text = viewModel.log.toString()
        refreshFileList()
    }

    private fun refreshFileList() {
        fileAdapter.submit(viewModel.files.toList())
        binding.tvSelectedCount.text = if (viewModel.files.isEmpty()) {
            getString(R.string.selected_none)
        } else {
            getString(R.string.selected_count, viewModel.files.size)
        }
        binding.btnUpload.isEnabled = viewModel.files.isNotEmpty() && !isBusy()
    }

    private fun startUpload() {
        val files = viewModel.files.toList()
        if (files.isEmpty()) {
            toast(getString(R.string.upload_no_files))
            return
        }
        val branch = binding.etBranch.text?.toString()?.trim().orEmpty().ifBlank { defaultBranch }
        val folder = binding.etTargetFolder.text?.toString()?.trim()?.trim('/').orEmpty()
        val message = binding.etCommitMessage.text?.toString()?.trim().orEmpty()
            .ifBlank { getString(R.string.default_commit_message) }

        setBusy(true)
        lifecycleScope.launch {
            var succeeded = 0
            var failed = 0
            for (file in files) {
                val path = if (folder.isEmpty()) file.name else folder + "/" + file.name
                try {
                    appendLog(getString(R.string.log_uploading, path))
                    val bytes = withContext(Dispatchers.IO) {
                        contentResolver.openInputStream(file.uri)?.use { it.readBytes() }
                    } ?: throw IOException("Cannot open the selected file")

                    val content = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    val sha = GitHubApi.fileSha(tokenStore.token, owner, repoName, path, branch)
                    val commit = GitHubApi.putFile(
                        tokenStore.token, owner, repoName, path, branch, message, content, sha
                    )
                    succeeded++
                    val shortCommit = if (commit.length >= 7) commit.substring(0, 7) else commit
                    appendLog(
                        getString(
                            if (sha == null) R.string.log_created else R.string.log_updated,
                            path,
                            shortCommit
                        )
                    )
                } catch (e: Exception) {
                    failed++
                    appendLog(getString(R.string.log_failed, path, e.message.orEmpty()))
                }
            }
            setBusy(false)
            toast(getString(R.string.upload_done, succeeded, failed))
            if (failed == 0) {
                viewModel.files.clear()
                refreshFileList()
            }
        }
    }

    private fun setBusy(busy: Boolean) {
        binding.progressUpload.visibility = if (busy) View.VISIBLE else View.GONE
        binding.btnUpload.isEnabled = !busy && viewModel.files.isNotEmpty()
        binding.btnPickFiles.isEnabled = !busy
        binding.etBranch.isEnabled = !busy
        binding.etTargetFolder.isEnabled = !busy
        binding.etCommitMessage.isEnabled = !busy
    }

    private fun isBusy(): Boolean = binding.progressUpload.visibility == View.VISIBLE

    private fun appendLog(line: String) {
        viewModel.addLog(line)
        binding.tvLog.text = viewModel.log.toString()
        binding.scrollUpload.post { binding.scrollUpload.fullScroll(View.FOCUS_DOWN) }
    }

    private fun describe(uri: Uri): FileMeta {
        var name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        var size = 0L
        try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                }
            }
        } catch (e: Exception) {
            // Keep the fallback name and size.
        }
        if (name.isBlank()) name = "file"
        return FileMeta(name, size)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private data class FileMeta(val name: String, val size: Long)

    companion object {
        const val EXTRA_OWNER = "extra_owner"
        const val EXTRA_REPO = "extra_repo"
        const val EXTRA_BRANCH = "extra_branch"
        const val EXTRA_FULL_NAME = "extra_full_name"

        /** The contents API accepts up to 100 MB; 25 MB keeps memory use safe on a phone. */
        private const val MAX_BYTES = 25L * 1024L * 1024L
    }
}
