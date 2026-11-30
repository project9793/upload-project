package com.project9793.githubuploader.ui

import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.project9793.githubuploader.R
import com.project9793.githubuploader.databinding.DialogCreateRepoBinding

/** Small dialog that collects the details for POST /user/repos. */
object CreateRepoDialog {

    fun show(
        activity: AppCompatActivity,
        onCreate: (name: String, description: String, isPrivate: Boolean, autoInit: Boolean) -> Unit
    ) {
        val binding = DialogCreateRepoBinding.inflate(activity.layoutInflater)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.create_repo_title)
            .setView(binding.root)
            .setPositiveButton(R.string.action_create, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = binding.etRepoName.text?.toString()?.trim().orEmpty()
                val description = binding.etRepoDescription.text?.toString()?.trim().orEmpty()
                if (!isValidRepoName(name)) {
                    binding.tvDialogError.text = activity.getString(R.string.error_repo_name)
                    binding.tvDialogError.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                dialog.dismiss()
                onCreate(name, description, binding.switchPrivate.isChecked, binding.switchAutoInit.isChecked)
            }
        }
        dialog.show()
    }

    /** GitHub allows letters, digits, dot, dash and underscore. */
    fun isValidRepoName(name: String): Boolean {
        if (name.isEmpty() || name == "." || name == "..") return false
        return name.matches(Regex("^[A-Za-z0-9._-]{1,100}$"))
    }
}
