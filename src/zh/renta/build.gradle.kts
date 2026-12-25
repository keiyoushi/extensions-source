import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Renta!"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "zh-Hant"
        baseUrl = "https://tw.myrenta.com"
    }

    deeplink {
        path("/item/..*")
        path("/title/..*")
        path("/read/..*")
        path("/smpl/..*")
    }
}
