import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga18.Club"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "manga18"

    source {
        lang = "en"
        baseUrl = "https://manga18.club"
    }
}
