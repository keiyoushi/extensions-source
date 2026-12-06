import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga18fx"
    versionCode = 59
    contentWarning = ContentWarning.NSFW
    theme = "yiimadara"

    listOf("all", "en").forEach { language ->
        source {
            lang = language
            baseUrl = "https://manga18fx.com"

            if (language == "en") id = 3157287889751723714L
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
