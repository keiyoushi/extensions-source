# Libraries and dependencies

## Extension API

Extensions compile against the `stub` module, derived from [tachiyomix](https://github.com/mihonapp/tachiyomix)
1.6 with some changes. It provides some interfaces and stubs from the [app](https://github.com/mihonapp/mihon)
for compilation purposes. The actual implementations can be found [in the Mihon source code](https://github.com/mihonapp/mihon/tree/main/app/src/main/java/eu/kanade/tachiyomi/source).
Referencing the actual implementation will help with understanding extensions' call flow.

## Adding a lib dependency

Declare the module in your extension's `build.gradle.kts`:

```kotlin
dependencies {
    implementation(project(":lib:<name>"))
}
```

> [!TIP]
> For multi-source themes in `lib-multisrc/`, use `api()` instead of `implementation()` so the dependency is transitively available to all extensions using the theme.

For example:

```kotlin
dependencies {
    implementation(project(":lib:dataimage"))
}
```

Gradle resolves transitive dependencies automatically, so you only need to declare the lib you are
directly using.

## Creating a new lib

If no existing lib fits your needs and the functionality is generic enough to be shared across
multiple extensions, you can create a new one.

A lib follows this structure:

```console
lib/<mylibname>/
├── build.gradle.kts
└── src
    └── keiyoushi
        └── lib
            └── <mylibname>
                └── MyLib.kt
```

The `build.gradle.kts` must apply the `kei.plugins.library` plugin:

```kotlin
plugins {
    alias(kei.plugins.library)
}
```

If your lib depends on another lib, declare it in the same file:

```kotlin
plugins {
    alias(kei.plugins.library)
}

dependencies {
    implementation(project(":lib:other-lib")) // Replace with the actual other library name
}
```

Place your code in the package `keiyoushi.lib.<mylibname>`. Document public API with KDoc so
contributors can understand the lib without needing to read `CONTRIBUTING.md`. `./gradlew :dokkaGenerate`
builds the reference into `build/dokka/html` and fails on unresolved KDoc links, as CI does.

Unit tests go in `lib/<mylibname>/test`, with fixtures in `lib/<mylibname>/test-resources`. CI runs
them for any lib that has a `test` directory.

## Keiyoushi Runtime

The [Keiyoushi Runtime](https://github.com/keiyoushi/runtime) is an extension built in its own
repo. It carries code that should exist once per app process, not once per extension: code that
keeps process-wide state, native code, or anything large. Small pure helpers stay in an ordinary
lib here. Users install it from the runtime's
[GitHub releases](https://github.com/keiyoushi/runtime/releases/latest), and its own repo keeps it
updated; it isn't listed in this repo's index.

A runtime module is added in keiyoushi/runtime: its contract, an interface extending
`RuntimeContract`, is published as `com.github.keiyoushi.runtime:api-<module>`, and the runtime
serves the implementation. Contract rules and API levels are documented there.

A lib here calls a module through its contract. It declares the module and the API level it
needs, and depends on the module's api artifact, which brings in the runtime's `contract`
(`libs.keiyoushi.runtime.contract`):

```kotlin
keiyoushiRuntime {
    requires("<module>", api = 1)
}

dependencies {
    implementation(libs.keiyoushi.runtime.api.<module>)
}
```

```kotlin
private val runtime by lazy { RuntimeModules.<module>.bind<MyContract>() }
```

`RuntimeModules` is generated in the lib's package. The app loads extensions in parallel, so a source's
init can run before the runtime has loaded: use the suspending `awaitBind<MyContract>()` there, which waits
for it while the app starts. Calls go to the newest runtime loaded in the app. When the runtime is missing, older than the required API level, or lacks one of the
contract's functions, `bind()` or the call throws an `IOException` that tells the user what to
install or update. When a function reports a catalog ID it doesn't know (a patch, a format), turn
it into `RuntimeModules.<module>.needsUpdate("<id>")`, the same "Update Keiyoushi Runtime" error,
so "the runtime is too old" stays apart from "this device isn't supported".

The build doesn't check `requires` against a runtime release; raise the `keiyoushi-runtime` version in
`gradle/libs.versions.toml` when a lib needs a newer contract.

## Additional dependencies

If you find yourself needing additional functionality, you can add more dependencies to your `build.gradle.kts`
file. Many of [the dependencies](https://github.com/mihonapp/mihon/blob/main/app/build.gradle.kts)
from the app are exposed to extensions by default.

> [!NOTE]
> Several dependencies are already exposed to all extensions via Gradle's version catalog.
> To view which are available check the `gradle/libs.versions.toml` file.

Notice that we're using `compileOnly` instead of `implementation` if the app already contains it.
You could use `implementation` instead for a new dependency, or if you prefer not to rely on whatever
the main app has at the expense of app size.

> [!TIP]
> Use `compileOnlyApi` (not `compileOnly`) when a dependency is provided by the app but also needs to be visible to consumers of your module (e.g. when building a theme or a library).

> [!IMPORTANT]
> Using `compileOnly` restricts you to versions that must be compatible with those used in
> [the latest stable version of the app](https://github.com/mihonapp/mihon/releases/latest).
