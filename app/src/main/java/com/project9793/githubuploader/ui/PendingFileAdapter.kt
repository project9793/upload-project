package com.project9793.githubuploader.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.project9793.githubuploader.data.PickedFile
import com.project9793.githubuploader.databinding.ItemPendingFileBinding
import java.util.Locale

/** Shows the files chosen on the upload screen, each with a remove button. */
class PendingFileAdapter(
    private val onRemove: (PickedFile) -> Unit
) : RecyclerView.Adapter<PendingFileAdapter.FileViewHolder>() {

    private val items = mutableListOf<PickedFile>()

    fun submit(files: List<PickedFile>) {
        items.clear()
        items.addAll(files)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FileViewHolder {
        val binding = ItemPendingFileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return FileViewHolder(binding)
    }

    override fun onBindViewHolder(holder: FileViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class FileViewHolder(
        private val binding: ItemPendingFileBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(file: PickedFile) {
            binding.tvFileName.text = file.relativePath
            binding.tvFileSize.text = formatSize(file.size)
            binding.btnRemoveFile.setOnClickListener { onRemove(file) }
        }
    }

    companion object {
        fun formatSize(bytes: Long): String = when {
            bytes < 1024 -> String.format(Locale.US, "%d B", bytes)
            bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }
}
