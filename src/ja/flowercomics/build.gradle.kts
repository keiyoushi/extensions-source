import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Flower Comics"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://flowercomics.jp"
    }
}
