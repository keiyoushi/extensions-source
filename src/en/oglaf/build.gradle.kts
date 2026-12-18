import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Oglaf"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://www.oglaf.com"
    }
}
