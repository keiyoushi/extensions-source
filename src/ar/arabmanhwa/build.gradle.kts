import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ArabManhwa"
    versionCode = 58
    contentWarning = ContentWarning.NSFW

    source {
        name = "ArabManhwa"
        lang = "ar"
        baseUrl = "https://arabmanhwa.com"
    }
}
