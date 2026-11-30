package com.project9793.githubuploader

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.project9793.githubuploader.data.GitHubApi
import com.project9793.githubuploader.data.Repo
import com.project9793.githubuploader.data.TokenStore
import com.project9793.githubuploader.databinding.ActivityMainBinding
import com.project9793.githubuploader.ui.CreateRepoDialog
import com.project9793.githubuploader.ui.RepoAdapter
import kotlinx.coroutines.launch

/**
 * Sign in with a personal access token, list the account's repositories,
 * and create a new repository.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var tokenStore: TokenStore
    private lateinit var adapter: RepoAdapter
    private val allRepos = mutableListOf<Repo>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        tokenStore = TokenStore(this)
        adapter = RepoAdapter { repo -> openRepo(repo) }
        binding.rvRepos.layoutManager = LinearLayoutManager(this)
        binding.rvRepos.adapter = adapter

        binding.etToken.setText(tokenStore.token)
        binding.btnSaveToken.setOnClickListener { saveTokenAndLoad() }
        binding.btnClearToken.setOnClickListener { clearToken() }
        binding.swipeRefresh.setOnRefreshListener { loadRepos() }
        binding.fabCreateRepo.setOnClickListener { showCreateRepoDialog() }
        binding.etSearch.doAfterTextChanged { filter(it?.toString().orEmpty()) }

        if (tokenStore.isSignedIn) {
            binding.cardToken.visibility = View.GONE
            verifyAndLoad()
        } else {
            showSignedOutState()
        }
    }

    private fun saveTokenAndLoad() {
        val token = binding.etToken.text?.toString()?.trim().orEmpty()
        if (token.isEmpty()) {
            toast(getString(R.string.token_missing))
            return
        }
        tokenStore.token = token
        binding.cardToken.visibility = View.GONE
        verifyAndLoad()
    }

    private fun clearToken() {
        tokenStore.clear()
        binding.etToken.setText("")
        allRepos.clear()
        adapter.submit(emptyList())
        showSignedOutState()
    }

    private fun showSignedOutState() {
        binding.cardToken.visibility = View.VISIBLE
        binding.tvStatus.text = getString(R.string.status_signed_out)
        binding.tvEmpty.text = getString(R.string.empty_repos_signed_out)
        binding.tvEmpty.visibility = View.VISIBLE
        binding.swipeRefresh.visibility = View.GONE
    }

    /** GET /user first: it proves the token works before any repository call is made. */
    private fun verifyAndLoad() {
        if (!tokenStore.isSignedIn) {
            showSignedOutState()
            return
        }
        setLoading(true)
        lifecycleScope.launch {
            try {
                val user = GitHubApi.currentUser(tokenStore.token)
                binding.tvStatus.text = getString(R.string.status_signed_in, user.login)
                binding.swipeRefresh.visibility = View.VISIBLE
                loadRepos()
            } catch (e: Exception) {
                setLoading(false)
                binding.tvStatus.text = getString(R.string.status_error, e.message.orEmpty())
                binding.cardToken.visibility = View.VISIBLE
                toast(getString(R.string.status_error, e.message.orEmpty()))
            }
        }
    }

    private fun loadRepos() {
        if (!tokenStore.isSignedIn) {
            showSignedOutState()
            return
        }
        setLoading(true)
        lifecycleScope.launch {
            try {
                allRepos.clear()
                allRepos.addAll(GitHubApi.listRepos(tokenStore.token))
                binding.swipeRefresh.visibility = View.VISIBLE
                filter(binding.etSearch.text?.toString().orEmpty())
            } catch (e: Exception) {
                allRepos.clear()
                adapter.submit(emptyList())
                binding.tvEmpty.text = getString(R.string.status_error, e.message.orEmpty())
                binding.tvEmpty.visibility = View.VISIBLE
            } finally {
                setLoading(false)
            }
        }
    }

    private fun filter(query: String) {
        val needle = query.trim().lowercase()
        val filtered = if (needle.isEmpty()) {
            allRepos.toList()
        } else {
            allRepos.filter { repo ->
                repo.fullName.lowercase().contains(needle) ||
                    repo.description.lowercase().contains(needle)
            }
        }
        adapter.submit(filtered)
        binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        binding.tvEmpty.text = if (allRepos.isEmpty()) {
            getString(R.string.empty_repos)
        } else {
            getString(R.string.empty_search)
        }
    }

    private fun showCreateRepoDialog() {
        if (!tokenStore.isSignedIn) {
            toast(getString(R.string.token_missing))
            return
        }
        CreateRepoDialog.show(this) { name, description, isPrivate, autoInit ->
            createRepo(name, description, isPrivate, autoInit)
        }
    }

    private fun createRepo(name: String, description: String, isPrivate: Boolean, autoInit: Boolean) {
        setLoading(true)
        lifecycleScope.launch {
            try {
                val repo = GitHubApi.createRepo(tokenStore.token, name, description, isPrivate, autoInit)
                toast(getString(R.string.repo_created, repo.fullName))
                loadRepos()
            } catch (e: Exception) {
                setLoading(false)
                toast(getString(R.string.status_error, e.message.orEmpty()))
            }
        }
    }

    private fun openRepo(repo: Repo) {
        startActivity(
            Intent(this, UploadActivity::class.java).apply {
                putExtra(UploadActivity.EXTRA_OWNER, repo.owner)
                putExtra(UploadActivity.EXTRA_REPO, repo.name)
                putExtra(UploadActivity.EXTRA_BRANCH, repo.defaultBranch)
                putExtra(UploadActivity.EXTRA_FULL_NAME, repo.fullName)
            }
        )
    }

    private fun setLoading(loading: Boolean) {
        binding.swipeRefresh.isRefreshing = loading
        binding.progressTop.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
