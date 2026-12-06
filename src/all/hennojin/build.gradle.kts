import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hennojin"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    listOf("en", "ja").forEach {
        source {
            lang = it
            baseUrl = "https://hennojin.com"
        }
    }
}
