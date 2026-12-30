# Multi-source themes

The `lib-multisrc` directory houses source code useful when multiple source
sites use the same site generator tool (usually a CMS). Their similarity prompts code reuse through inheritance or composition, referred to here as a **theme**.

Themes are provided as libraries within `lib-multisrc`. You can apply a theme to an extension by specifying the `theme` property in its `build.gradle.kts` file.

## Creating a new theme

To create a new theme, set up a new module inside the `lib-multisrc` directory. The structure is similar to a regular extension, but it acts as a base library that other extensions can depend on.

### Theme directory structure

```console
$ tree lib-multisrc/<theme_name>/
lib-multisrc/<theme_name>/
├── build.gradle.kts
└── src
    └── eu
        └── kanade
            └── tachiyomi
                └── multisrc
                    └── <theme_name>
                        └── <ThemeName>.kt
```

`<theme_name>` should be adapted from the CMS or theme name and can only contain lowercase ASCII letters and digits. Your theme code must be placed in the package `eu.kanade.tachiyomi.multisrc.<theme_name>`.

### Theme build.gradle.kts

Ensure that your new theme's `build.gradle.kts` file follows this structure:

```kotlin
plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 1
}
```

If the CMS generates URLs with a consistent structure shared by all sites built on it, you can declare deeplinks here as well. Every extension using this theme inherits them automatically:

```kotlin
keiyoushi {
    baseVersionCode = 1

    deeplink {
        path("/manga/..*")
        path("/chapter/..*")
    }
}
```

When no `host()` is specified in a theme `deeplink {}` block, the host is resolved at build time from each individual extension's `baseUrl`, so the same path patterns apply to every site without hardcoding hostnames in the theme.

| Field             | Description                                                                                                                                                                                                                                                              |
|-------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `baseVersionCode` | The theme's base version code. This must be a positive integer and **incremented** whenever a change is made to the theme implementation that affects the extensions. This increments the version of every extension using the theme.                                    |
| `deeplink {}`     | Declares URL deeplink patterns inherited by all extensions using this theme. See [URL intent filter](extension-module.md#url-intent-filter).                                                                                                                                                |

### Theme main class

The theme's main class (e.g., `<ThemeName>.kt`) contains the default implementation for the source sites. It should be declared as an `abstract class` extending `KeiSource`, allowing individual extensions to inherit and override its properties and methods.

```kotlin
package eu.kanade.tachiyomi.multisrc.example // Replace 'example' with your theme name

import keiyoushi.source.KeiSource

abstract class ExampleTheme : KeiSource() {

    // name, lang, and baseUrl are inherited from KeiSource. They are automatically
    // overridden and injected by the KSP generator via each extension's `source {}`
    // block. Do not declare them in the constructor.

    // Theme default implementation...

}
```

## Using a Theme

To use a theme in your extension, follow the regular extension creation steps and configure `theme` in your `build.gradle.kts`:

```kotlin
// build.gradle.kts
keiyoushi {
    name = "Example" // Replace with your actual source name
    theme = "example" // Replace with your actual theme name
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://example.com"
    }
}
```

```kotlin
// MySource.kt
package eu.kanade.tachiyomi.extension.en.mysource

import keiyoushi.annotation.Source

@Source
abstract class MySource : ExampleTheme() { // Replace 'ExampleTheme' with your theme name
    // name, lang, id, baseUrl injected automatically
    // override theme defaults as needed
}
```

The final extension version code is automatically calculated during the build as `theme.baseVersionCode + versionCode`.

Incrementing the theme's `baseVersionCode` therefore increments the version of every extension using it; see [Versioning](../CONTRIBUTING.md#versioning).

Because themes are provided as libraries, your extension's main class inherits directly from the theme's base class.

Site-specific overrides, custom functions, or custom icons are implemented directly in your extension's module (`src/<lang>/<mysourcename>`) by overriding the inherited theme properties and functions.
