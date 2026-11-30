package com.project9793.githubuploader.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.project9793.githubuploader.R
import com.project9793.githubuploader.data.Repo
import com.project9793.githubuploader.databinding.ItemRepoBinding

/** Shows the repositories of the signed-in account. */
class RepoAdapter(
    private val onClick: (Repo) -> Unit
) : RecyclerView.Adapter<RepoAdapter.RepoViewHolder>() {

    private val items = mutableListOf<Repo>()

    fun submit(repos: List<Repo>) {
        items.clear()
        items.addAll(repos)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RepoViewHolder {
        val binding = ItemRepoBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return RepoViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RepoViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class RepoViewHolder(
        private val binding: ItemRepoBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(repo: Repo) {
            val context = binding.root.context
            binding.tvRepoName.text = repo.name
            binding.tvRepoMeta.text = repo.fullName + "  ·  " + repo.defaultBranch
            binding.tvRepoDescription.text = repo.description.ifBlank {
                context.getString(R.string.repo_no_description)
            }
            binding.tvRepoVisibility.text = context.getString(
                if (repo.isPrivate) R.string.repo_private else R.string.repo_public
            )
            binding.root.setOnClickListener { onClick(repo) }
        }
    }
}
