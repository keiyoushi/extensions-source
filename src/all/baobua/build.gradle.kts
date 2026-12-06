import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BaoBua"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://baobua.net"
    }

    deeplink {
        host("baobua.net")
        path("/category/..*")
        path("/spot/..*")
    }
}
