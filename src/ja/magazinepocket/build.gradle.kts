import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Magazine Pocket"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://pocket.shonenmagazine.com"
        versionId = 2
    }
}
