package com.project9793.githubuploader.data

/** The GitHub account the token belongs to. */
data class GitHubUser(
    val login: String,
    val name: String,
    val avatarUrl: String
)

/** A repository owned by the signed-in account (or an organisation it can write to). */
data class Repo(
    val name: String,
    val owner: String,
    val fullName: String,
    val description: String,
    val isPrivate: Boolean,
    val defaultBranch: String,
    val htmlUrl: String
)
