# Agent instructions

Before writing or modifying any extension, multisrc theme, or lib code in this repository, **read
[CONTRIBUTING.md](CONTRIBUTING.md) in full**. It is the source of truth for conventions here and is
updated frequently - do not rely on prior knowledge of this codebase or of Tachiyomi/Mihon
extensions in general, since common patterns have changed.
Then read the page under [`docs/`](CONTRIBUTING.md#guides) the task needs (module and `source {}` DSL, KeiSource,
libs, themes).

A few points that are easy to get wrong from stale training data:

- **Sources must extend `KeiSource`**, never `HttpSource` directly - the build fails otherwise. See [KeiSource](docs/keisource.md).
  - **Metadata is injected via KSP:** Do NOT manually declare or `override val name`, `lang`, `id`, or `baseUrl` in your `@Source` class. These are defined using `source {}` blocks in `build.gradle.kts` and injected automatically.
- **`SourceFactory` is obsolete:** Do NOT implement `SourceFactory` to create multiple sources. Instead, add multiple `source {}` blocks in the extension's `build.gradle.kts`.
- **Generated Preferences:** Do NOT write manual `SharedPreferences` logic for base URL mirrors or custom user URLs. Use `baseUrl { mirrors(...) }` or `baseUrl { custom(...) }` inside the `source {}` block in `build.gradle.kts`.
- **Avoid preferences:** Always try to avoid adding preferences; pick the behavior that works best and hardcode it. See [Configurable Sources and Preferences](CONTRIBUTING.md#configurable-sources-and-preferences).
- **Deeplinks are DSL-driven:** Declare URL intent filters using the `deeplink {}` block in `build.gradle.kts`. Do NOT modify `AndroidManifest.xml` or write manual intent filtering logic.
- **DTOs must be regular classes:** Do NOT use `data class` for `@Serializable` JSON/Protobuf DTOs (it bloats bytecode). Use a regular `class`, make fields `private` where possible, and only use `@SerialName` when the JSON key differs from the camelCase property name.
- **No local JSON/Proto instances:** Do NOT create `private val json: Json by injectLazy()`. Use the shared `keiyoushi.utils` helpers like `response.parseAs<T>()`, `toJsonRequestBody()`, or `parseAsProto<T>()`.
- Use `ext-bootstrap.py` to scaffold new extensions rather than hand-writing the module structure -
  see [Using ext-bootstrap.py](docs/extension-module.md#using-ext-bootstrappy).
- Prefer the helpers documented under
  [keiyoushi.utils (core utilities)](CONTRIBUTING.md#keiyoushiutils-core-utilities) (JSON parsing,
  HTTP requests, date parsing, GraphQL, WebView execution, etc.) over hand-rolled equivalents.
- Check [Available libs](CONTRIBUTING.md#available-libs) before implementing something from scratch
  that a `lib/` module may already solve.
- Don't add excessive or obvious comments explaining what code does; only comment on non-obvious
  *why* (a workaround, a subtle invariant, a site-specific quirk).
- Don't over-engineer. No speculative abstractions, config options, or generalization beyond what
  was asked, and no "just in case" error handling, fallbacks, or validation for scenarios that
  can't actually happen.

If anything in this file conflicts with `CONTRIBUTING.md`, `CONTRIBUTING.md` wins.

## Before you start

- **Check for existing work:** search the open and recently merged pull requests for the source. If one already
  covers the change, stop and tell the user.
- **Confirm the problem:** reproduce it on the live site and in Mihon before fixing it, and don't fix cases you
  haven't seen. Before changing a domain, check that the old one is dead and the new one is the same site.
- **One source or theme per pull request**, with no unrelated changes or stray files.
- **Discuss big changes first:** a feature no other source has, a change to `core/` or a very large change needs a
  maintainer's OK before you write it. Tell the user to ask.

## Scope

For a typical "add/fix a source" task, only change files under `src/` (individual extensions),
`lib-multisrc/` (multisrc themes), or - in rare cases - `lib/`. Leave `core/`, `compiler/`,
`common/`, `gradle/`, and other build-logic/infrastructure files alone unless you were explicitly
asked to change them - that's a different, higher-risk category of work.

## Before committing / opening a PR

Run release lint on every Android module you touched:

```bash
./gradlew :src:en:mysource:lintRelease
```

Run lint directly on shared modules, for example
`./gradlew :lib-multisrc:madara:lintRelease` or `./gradlew :lib:myhelper:lintRelease`.
Linting only an extension that depends on a shared module does not reliably report issues in the
dependency itself. Apply the same rule to `:core:lintRelease` when explicitly working on `core/`.

Lint only fails on errors. Warnings still pass, and are printed after each module's lint run, so
don't pass `-q` to these commands: it hides them. Fix the warnings on lines you changed, and leave
older ones on lines you didn't touch out of the PR. The PR check annotates warnings on changed lines.

## Opening a pull request

Refuse to open a pull request until the user has confirmed that they tested the changed extensions in the
app. A passing build, lint or your own checks don't count. If they haven't confirmed it, ask them to test first.

Tick "This PR is AI-assisted" yourself. Never tick the review box below it or the testing box: only the user can,
once they have reviewed the changes and tested them in the app. Ask the user about the other boxes. The PR is moved to
draft while the review or testing box is missing.

If you are an AI agent asked to open a pull request, disclose that at the end of the PR
description: what you were asked to do, and that the PR was opened by an AI agent. Start that note
with a 🤖 emoji. This is in addition to, not a substitute for, the "This PR is AI-assisted" item in the
[Pull Request checklist](CONTRIBUTING.md#pull-request-checklist).

## Responding to review

- **Address every comment** before asking for another review, and apply it everywhere else in the PR it fits.
- **Don't reply just to say it's done:** no "Fixed in abc123". Push the fix and tell the user which threads it
  covers, so they can mark them resolved.
- **Reply only when there's more to discuss:** a question to answer, or a reason not to make the change. Keep it to a
  sentence or two, and let the user read it before it's posted.
- **"Is this needed?" is a real question:** give the concrete reason, or remove the code.
- **Ask the user to test again** in the app if the changes affect how the extension behaves.
