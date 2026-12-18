# Setup

## Prerequisites

Contributors are expected to know the following; reviewers don't teach them.

- Basic [Android development](https://developer.android.com/)
- [Kotlin](https://kotlinlang.org/)
- Java Development Kit (JDK) 17 or higher (required by the Gradle build system and Android Gradle Plugin)
- Web scraping
  - [HTML](https://developer.mozilla.org/en-US/docs/Web/HTML)
  - [CSS selectors](https://developer.mozilla.org/en-US/docs/Web/CSS/CSS_Selectors)
  - [OkHttp](https://square.github.io/okhttp/)
  - [JSoup](https://jsoup.org/)

### Tools

- [Android Studio](https://developer.android.com/studio)
- [Java Development Kit (JDK) 17+](https://adoptium.net/)
- Emulator or phone with developer options enabled and a recent version of Mihon installed
- [Icon Generator](https://as280093.github.io/AndroidAssetStudio/icons-launcher.html)
- [Try jsoup](https://try.jsoup.org/)

### Cloning the repository

The repository is large: a partial, sparse clone that skips unrelated sources is faster to pull,
navigate and build, and uses less disk and network.

<details><summary>Steps</summary>

1. Do a partial clone.

   ```bash
   git clone --filter=blob:none --sparse <fork-repo-url>
   cd extensions-source/
   ```

2. Configure sparse checkout (cone mode, with the sparse index).

   ```bash
   git sparse-checkout set --cone --sparse-index
   # add project folders
   git sparse-checkout add common compiler core docs gradle lib lib-multisrc lint-rules stub
   # add a single source
   git sparse-checkout add src/<lang>/<source>
   ```

   To remove a source, delete the lines you added from `.git/info/sparse-checkout`; leave the
   generated lines alone.

3. Configure remotes.

   ```bash
   # add upstream
   git remote add upstream <keiyoushi-repo-url>
   # optionally disable push to upstream
   git remote set-url --push upstream no_pushing
   # optionally fetch main only (ignore all other branches)
   git config remote.upstream.fetch "+refs/heads/main:refs/remotes/upstream/main"
   # update remotes
   git remote update
   # track main of upstream instead of fork
   git branch main -u upstream/main
   ```

4. Useful configurations. (optional)

   ```bash
   # prune obsolete remote branches on fetch
   git config remote.origin.prune true
   # fast-forward only when pulling main branch
   git config pull.ff only
   # Add an alias to sync main branch without fetching useless blobs.
   # If you run `git pull` to fast-forward in a blobless clone like this,
   # all blobs (files) in the new commits are still fetched regardless of
   # sparse rules, which makes the local repo accumulate unused files.
   # Use `git sync-main` to avoid this. Be careful if you have changes
   # on main branch, which is bad practice.
   git config alias.sync-main '!git switch main && git fetch upstream && git reset --keep FETCH_HEAD'
   ```

5. Later, if you change the sparse checkout filter, run `git sparse-checkout reapply`.

Read more on
[Git's object model](https://github.blog/2020-12-17-commits-are-snapshots-not-diffs/),
[partial clone](https://github.blog/2020-12-21-get-up-to-speed-with-partial-clone-and-shallow-clone/),
[sparse checkout](https://github.blog/2020-01-17-bring-your-monorepo-down-to-size-with-sparse-checkout/),
[sparse index](https://github.blog/2021-11-10-make-your-monorepo-feel-small-with-gits-sparse-index/),
and [negative refspecs](https://github.blog/2020-10-19-git-2-29-released/#user-content-negative-refspecs).

</details>

### Loading a subset of Gradle modules

By default, all individual and multisrc extensions are loaded for local development.
This may be inconvenient and can drastically slow down your system when working on a single extension.

To adjust which modules are loaded, make adjustments to the `settings.gradle.kts` file as needed. Comment out `loadAllIndividualExtensions()` and uncomment `loadIndividualExtension("<lang>", "<name>")` to specify the single extension you want to work on. This helps avoid loading unnecessary modules, making the build process more efficient and preventing your CPU from being overworked.

## Running

To launch the app straight into Browse, put this in the extension run configuration's `Launch Flags` (Debug build
of Mihon):

```bash
-W -S -n app.mihon.dev/eu.kanade.tachiyomi.ui.main.MainActivity -a eu.kanade.tachiyomi.SHOW_CATALOGUES
```

For other builds, replace `app.mihon.dev`:

- Release build: `app.mihon`
- Preview build: `app.mihon.debug`

> [!IMPORTANT]
> On Android 11 and higher, enable `Always install with package manager` in the run configuration; otherwise Android
> Studio may run an older build of the extension.

## Building

APKs can be created in Android Studio via `Build > Build Bundle(s) / APK(s) > Build APK(s)` or
`Build > Generate Signed Bundle / APK`.

If you decide to build the APK from the command line, use the following
command:

```console
// For a single apk, use this command
$ ./gradlew :src:<lang>:<source>:assembleDebug
```

Before committing or linting, format all Kotlin files and Gradle scripts to match repository standards:

```console
$ ./gradlew spotlessApply
```

As a final check before submitting, run release lint on every Android module you touched:

```console
$ ./gradlew :src:<lang>:<source>:lintRelease
```

Run lint directly on shared modules, such as
`./gradlew :lib-multisrc:<theme>:lintRelease` or `./gradlew :lib:<name>:lintRelease`.
Linting only an extension that depends on a shared module does not reliably report issues in the
dependency itself. If you explicitly changed `core/`, run `./gradlew :core:lintRelease` as well.

Lint only fails on errors, but it prints warnings too: fix the ones on lines you changed. The PR
check shows them as annotations on the changed lines.
