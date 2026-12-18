import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KadoComi"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        name = "カドコミ"
        lang = "ja"
        baseUrl = "https://comic-walker.com"
    }
}
