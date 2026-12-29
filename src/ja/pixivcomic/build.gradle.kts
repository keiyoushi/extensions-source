import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Pixiv Comic"
    versionCode = 10
    contentWarning = ContentWarning.MIXED

    source {
        name = "Pixivコミック"
        lang = "ja"
        baseUrl = "https://comic.pixiv.net"
    }

    deeplink {
        path("/works/..*")
        path("/store/products/..*")
    }
}

dependencies {
    implementation(project(":lib:publus"))
}
