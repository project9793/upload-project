package com.project9793.githubuploader.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** An error returned by api.github.com, with the HTTP status kept for the caller. */
class GitHubException(
    val statusCode: Int,
    message: String,
    val body: String? = null
) : IOException(message)

/**
 * Thin REST client for the parts of the GitHub API this app needs:
 * who am I, list repositories, create a repository, and create/update a file (a commit = a push).
 *
 * Every call takes the personal access token explicitly so nothing is cached between accounts.
 */
object GitHubApi {

    private const val BASE_URL = "https://api.github.com"
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private fun builder(token: String, path: String): Request.Builder =
        Request.Builder()
            .url(BASE_URL + path)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "GitHubUploader-Android")

    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw GitHubException(response.code, readError(response.code, body), body)
            }
            body
        }
    }

    private fun readError(code: Int, body: String): String {
        val message = try {
            JSONObject(body).optString("message")
        } catch (e: Exception) {
            ""
        }
        val hint = when (code) {
            401 -> "Token is invalid or expired."
            403 -> "Token lacks the needed permission, or the API rate limit is reached."
            404 -> "Not found - the token may not have access to this repository."
            409 -> "The repository is empty."
            422 -> "GitHub rejected the request - check the values you entered."
            else -> ""
        }
        val detail = message.ifBlank { "HTTP " + code }
        return if (hint.isBlank()) detail else detail + " (" + hint + ")"
    }

    /** GET /user - used to check the token and show who is signed in. */
    suspend fun currentUser(token: String): GitHubUser {
        val json = JSONObject(execute(builder(token, "/user").get().build()))
        return GitHubUser(
            login = json.optString("login"),
            name = json.optString("name"),
            avatarUrl = json.optString("avatar_url")
        )
    }

    /** GET /user/repos - repositories the token can see, most recently updated first. */
    suspend fun listRepos(token: String): List<Repo> {
        val path = "/user/repos?per_page=100&sort=updated&affiliation=owner,collaborator,organization_member"
        val array = JSONArray(execute(builder(token, path).get().build()))
        val repos = ArrayList<Repo>(array.length())
        for (index in 0 until array.length()) {
            repos.add(toRepo(array.getJSONObject(index)))
        }
        return repos
    }

    /** POST /user/repos - creates a repository under the account that owns the token. */
    suspend fun createRepo(
        token: String,
        name: String,
        description: String,
        isPrivate: Boolean,
        autoInit: Boolean
    ): Repo {
        val payload = JSONObject().apply {
            put("name", name)
            put("description", description)
            put("private", isPrivate)
            put("auto_init", autoInit)
        }
        val request = builder(token, "/user/repos")
            .post(payload.toString().toRequestBody(JSON))
            .build()
        return toRepo(JSONObject(execute(request)))
    }

    /**
     * Returns the blob sha of a file, or null when the file does not exist yet.
     * The sha is required by GitHub when a file is overwritten.
     */
    suspend fun fileSha(
        token: String,
        owner: String,
        repo: String,
        path: String,
        branch: String
    ): String? {
        val url = "/repos/" + enc(owner) + "/" + enc(repo) + "/contents/" + encodePath(path) +
            "?ref=" + enc(branch)
        return try {
            val json = JSONObject(execute(builder(token, url).get().build()))
            json.optString("sha").ifBlank { null }
        } catch (e: GitHubException) {
            if (e.statusCode == 404) null else throw e
        }
    }

    /**
     * PUT /repos/{owner}/{repo}/contents/{path} - writes the file and therefore creates a commit.
     * Returns the new commit sha (may be blank if GitHub did not return one).
     */
    suspend fun putFile(
        token: String,
        owner: String,
        repo: String,
        path: String,
        branch: String,
        message: String,
        contentBase64: String,
        sha: String?
    ): String {
        val url = "/repos/" + enc(owner) + "/" + enc(repo) + "/contents/" + encodePath(path)
        val payload = JSONObject().apply {
            put("message", message)
            put("content", contentBase64)
            if (sha != null) put("sha", sha)
            if (branch.isNotBlank()) put("branch", branch)
        }
        return try {
            val body = execute(builder(token, url).put(payload.toString().toRequestBody(JSON)).build())
            JSONObject(body).optJSONObject("commit")?.optString("sha").orEmpty()
        } catch (e: GitHubException) {
            if (e.statusCode == 409 && branch.isNotBlank()) {
                // A repository created without a README has no branch yet, so GitHub refuses the
                // "branch" field. Retrying without it creates the first commit on the default branch.
                val retry = JSONObject().apply {
                    put("message", message)
                    put("content", contentBase64)
                    if (sha != null) put("sha", sha)
                }
                val body = execute(builder(token, url).put(retry.toString().toRequestBody(JSON)).build())
                JSONObject(body).optJSONObject("commit")?.optString("sha").orEmpty()
            } else {
                throw e
            }
        }
    }

    private fun enc(value: String): String = Uri.encode(value)

    private fun encodePath(path: String): String =
        path.split("/").filter { it.isNotEmpty() }.joinToString("/") { Uri.encode(it) }

    private fun toRepo(json: JSONObject): Repo {
        val owner = json.optJSONObject("owner")?.optString("login").orEmpty()
        val name = json.optString("name")
        val fallbackFullName = if (owner.isBlank()) name else owner + "/" + name
        return Repo(
            name = name,
            owner = owner,
            fullName = json.optString("full_name", fallbackFullName),
            description = if (json.isNull("description")) "" else json.optString("description"),
            isPrivate = json.optBoolean("private"),
            defaultBranch = if (json.isNull("default_branch")) "main" else json.optString("default_branch", "main").ifBlank { "main" },
            htmlUrl = json.optString("html_url")
        )
    }
}
