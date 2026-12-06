import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Goraku Web"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://gorakuweb.com"
    }
}
