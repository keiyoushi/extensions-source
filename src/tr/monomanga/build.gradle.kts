import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mono Manga"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "tr"
        baseUrl = "https://monomanga.com.tr"
    }
}
