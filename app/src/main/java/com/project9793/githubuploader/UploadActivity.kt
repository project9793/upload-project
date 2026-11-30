package com.project9793.githubuploader

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Base64
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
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
 * Picks single files or a whole folder (with every sub-folder) from the phone and commits them
 * to the selected repository. Every successful call is a real commit, i.e. a push to the branch.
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
                if (viewModel.files.any { it.relativePath == meta.name }) continue
                viewModel.files.add(PickedFile(uri, meta.name, meta.name, meta.size))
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

    private val pickFolder =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
            if (treeUri != null) {
                addFolder(treeUri)
            }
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
        binding.btnPickFolder.setOnClickListener { pickFolder.launch(null) }
        binding.btnClearFiles.setOnClickListener {
            viewModel.files.clear()
            refreshFileList()
        }
        binding.btnUpload.setOnClickListener { startUpload() }

        binding.tvLog.text = viewModel.log.toString()
        refreshFileList()
    }

    /** Walks a picked folder on a background thread and queues every file inside it. */
    private fun addFolder(treeUri: Uri) {
        setBusy(true)
        appendLog(getString(R.string.log_reading_folder))
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                try {
                    contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (e: Exception) {
                    // Some providers do not offer a persistable grant; the URI is readable now.
                }
                val result = mutableListOf<PickedFile>()
                val root = DocumentFile.fromTreeUri(this@UploadActivity, treeUri)
                if (root != null) {
                    collectFiles(root, "", result, 0)
                }
                result
            }

            var added = 0
            var skipped = 0
            for (file in found) {
                val duplicate = viewModel.files.any { it.relativePath == file.relativePath }
                if (file.size > MAX_BYTES || duplicate) {
                    skipped++
                    continue
                }
                viewModel.files.add(file)
                added++
            }
            setBusy(false)
            appendLog(getString(R.string.log_folder_done, added, skipped))
            if (found.isEmpty()) {
                toast(getString(R.string.folder_empty))
            } else if (found.size >= MAX_FILES) {
                toast(getString(R.string.folder_capped, MAX_FILES))
            }
            refreshFileList()
        }
    }

    private fun collectFiles(
        dir: DocumentFile,
        prefix: String,
        out: MutableList<PickedFile>,
        depth: Int
    ) {
        if (depth > MAX_DEPTH || out.size >= MAX_FILES) return
        for (child in dir.listFiles()) {
            if (out.size >= MAX_FILES) return
            val name = child.name ?: continue
            if (child.isDirectory) {
                // Build output and version-control folders are never useful in a commit.
                if (name == ".git" || name == ".gradle" || name == "build") continue
                val next = if (prefix.isEmpty()) name else prefix + "/" + name
                collectFiles(child, next, out, depth + 1)
            } else {
                val path = if (prefix.isEmpty()) name else prefix + "/" + name
                out.add(PickedFile(child.uri, name, path, child.length()))
            }
        }
    }

    private fun refreshFileList() {
        fileAdapter.submit(viewModel.files.toList())
        val totalBytes = viewModel.files.sumOf { it.size }
        binding.tvSelectedCount.text = if (viewModel.files.isEmpty()) {
            getString(R.string.selected_none)
        } else {
            getString(
                R.string.selected_count,
                viewModel.files.size,
                PendingFileAdapter.formatSize(totalBytes)
            )
        }
        binding.btnClearFiles.visibility =
            if (viewModel.files.isEmpty()) View.GONE else View.VISIBLE
        binding.btnUpload.isEnabled = viewModel.files.isNotEmpty() && !isBusy()
    }

    private fun startUpload() {
        val files = viewModel.files.toList()
        if (files.isEmpty()) {
            toast(getString(R.string.upload_no_files))
            return
        }
        val branch = binding.etBranch.text?.toString()?.trim().orEmpty().ifBlank { defaultBranch }
        val folder = binding.etTargetFolder.text?.toString()?.trim().orEmpty()
        val message = binding.etCommitMessage.text?.toString()?.trim().orEmpty()
            .ifBlank { getString(R.string.default_commit_message) }

        setBusy(true)
        lifecycleScope.launch {
            var succeeded = 0
            var failed = 0
            for (file in files) {
                val path = targetPath(folder, file.relativePath)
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

    /** Joins the optional target folder with the file's path inside the repository. */
    private fun targetPath(folder: String, relativePath: String): String {
        val cleanFolder = folder.trim().trim('/')
        val cleanPath = relativePath.trim().trim('/')
        return if (cleanFolder.isEmpty()) cleanPath else cleanFolder + "/" + cleanPath
    }

    private fun setBusy(busy: Boolean) {
        binding.progressUpload.visibility = if (busy) View.VISIBLE else View.GONE
        binding.btnUpload.isEnabled = !busy && viewModel.files.isNotEmpty()
        binding.btnPickFiles.isEnabled = !busy
        binding.btnPickFolder.isEnabled = !busy
        binding.btnClearFiles.isEnabled = !busy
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
        private const val MAX_FILES = 300
        private const val MAX_DEPTH = 12
    }
}
