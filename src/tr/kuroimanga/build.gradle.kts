import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kuroi Manga"
    versionCode = 7
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "tr"
        baseUrl = "https://www.kuroimanga.site"
    }
}
