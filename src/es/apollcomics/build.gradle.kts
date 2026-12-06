import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ApollComics"
    versionCode = 3
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "es"
        baseUrl = "https://apollcomics.es"
    }
}
