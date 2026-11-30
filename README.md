# GitHub Uploader (Android · Kotlin + XML)

An Android app that signs in to GitHub with a **personal access token**, lists the repositories of
the account (`project9793`), creates new repositories, and uploads files from the phone into a
repository. Each uploaded file is written with the GitHub *create or update file* endpoint, so
every upload is a real **commit / push** to the branch.

## Features

| Screen | What it does |
| --- | --- |
| Connect | Paste a personal access token, verify it with `GET /user`, token is stored encrypted (`EncryptedSharedPreferences` + Android keystore) |
| Repositories | Lists repositories with `GET /user/repos`, pull-to-refresh, search box, `+` button to create a repository (`POST /user/repos`) |
| Upload | Pick single files **or a whole folder** (all sub-folders included) from the phone, choose branch, optional target folder and commit message, then upload |

- Language: **Kotlin** (coroutines, no XML-free Compose), UI in **XML layouts** with Material 3 and ViewBinding.
- HTTP: OkHttp + `org.json` (no Retrofit/Gson, so no annotation processing).
- Updating an existing file is handled: the app reads the current blob `sha` first and sends it with
  the update, otherwise GitHub answers `422`.
- An empty repository (created without a README) has no branch yet; the app retries without the
  `branch` field so the first commit is created on the default branch.

## Create the token

1. Open <https://github.com/settings/tokens> while signed in as **project9793**.
2. **Classic token** → *Generate new token (classic)* → tick **repo** (needed to create repositories
   and write files). Copy the `ghp_…` value.
3. **Fine-grained token** (alternative) → select the account as owner, then:
   - *Repository access*: the repositories you want to upload to (or *All repositories*)
   - *Permissions → Contents*: **Read and write**
   - *Permissions → Administration*: **Read and write** (only needed to create repositories)
   Copy the `github_pat_…` value.

The token never leaves the phone except in the `Authorization` header sent to `api.github.com`.

## Build

Requirements: Android Studio (Koala or newer), JDK 17, Android SDK 34.

```bash
# Option 1 - Android Studio
#   File > Open > select the GitHubUploader folder, wait for the Gradle sync, press Run.

# Option 2 - command line (needs a local.properties with sdk.dir, or ANDROID_HOME set)
cd GitHubUploader
gradle wrapper --gradle-version 8.7   # only once, if gradle-wrapper.jar is missing
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

The project ships `gradle/wrapper/gradle-wrapper.properties` (Gradle 8.7) but not the
`gradle-wrapper.jar` binary. Android Studio regenerates it on the first sync; for the command line
run `gradle wrapper` once as shown above.

## Use

1. Launch the app, paste the token, tap **Save and connect**. The header shows `Signed in as project9793`.
2. Tap **+** to create a repository: name, description, private switch, and *Add a README* if you want
   a first commit immediately.
3. Tap a repository, then **Select files** (you can pick several), optionally set a target folder such
   as `images/2026`, keep or change the commit message, and tap **Upload and push**.
4. The log panel shows one line per file with the new commit sha, or the exact GitHub error message.

## Uploading a whole project

Tap **Select folder** on the upload screen and pick the project folder (for example the extracted
`GitHubUploader` folder). Every file inside it is queued with its sub-folder path
(`app/src/main/...`), so the repository gets the real structure in one go. `.git`, `.gradle` and
`build` folders are skipped; up to 300 files and 25 MB per file.

## Release APK

`app/build.gradle.kts` reads the signing details from environment variables
(`RELEASE_KEYSTORE_PATH`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`).
The GitHub Actions workflow `Update source and build release APK` creates a keystore once, keeps it
in the Actions cache and produces a signed `app-release.apk`.

## Limits

- Files are read into memory and Base64-encoded, so the app caps a file at **25 MB**. The GitHub
  contents API itself allows up to 100 MB; larger files need the Git Data (blob) API or a Git client.
- Binary files are fine (images, PDFs, APKs). GitHub will not render them, but they are stored intact.
- A 403 usually means the token lacks the permission or the API rate limit is hit; a 401 means the
  token is wrong or expired.

## Project layout

```
GitHubUploader/
├── settings.gradle.kts, build.gradle.kts, gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
└── app/
    ├── build.gradle.kts
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/project9793/githubuploader/
        │   ├── MainActivity.kt          # token, repository list, create repository
        │   ├── UploadActivity.kt        # pick files, upload / push, log
        │   ├── data/GitHubApi.kt        # REST calls (OkHttp)
        │   ├── data/Models.kt           # Repo, GitHubUser
        │   ├── data/PickedFile.kt       # chosen file (uri, name, size)
        │   ├── data/TokenStore.kt       # encrypted token storage
        │   └── ui/                      # adapters, dialog, ViewModel
        └── res/
            ├── layout/                  # activity_main, activity_upload, item_repo, item_pending_file, dialog_create_repo
            ├── values/                  # strings, colors, themes (Material 3)
            ├── drawable/, mipmap-*/     # icons
            └── ...
```
