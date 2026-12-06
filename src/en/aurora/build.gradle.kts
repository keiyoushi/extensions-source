import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "aurora"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    source {
        name = "Aurora"
        lang = "en"
        baseUrl = "https://comicaurora.com"
    }
}
