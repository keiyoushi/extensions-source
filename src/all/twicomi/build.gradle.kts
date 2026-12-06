import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Twicomi"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "all"
        baseUrl = "https://twicomi.com"
    }
}
