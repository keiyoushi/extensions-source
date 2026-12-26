import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "RokariComics"
    versionCode = 6
    contentWarning = ContentWarning.SAFE
    theme = "mangathemesia"

    source {
        lang = "en"
        baseUrl = "https://rokaricomics.com"
    }
}
