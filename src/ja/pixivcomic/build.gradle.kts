import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Pixiv Comic"
    versionCode = 8
    contentWarning = ContentWarning.MIXED

    source {
        name = "Pixivコミック"
        lang = "ja"
        baseUrl = "https://comic.pixiv.net"
    }
}

dependencies {
    implementation(project(":lib:publus"))
}
