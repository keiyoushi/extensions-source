import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LeesinComic"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl {
            custom("https://leesincomic.com")
        }
    }

    deeplink {
        path("/truyen/..*")
    }
}
