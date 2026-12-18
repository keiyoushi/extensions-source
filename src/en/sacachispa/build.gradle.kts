import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SACACHISPA"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://sacachispa.site"
    }

    deeplink {
        path("/manga/..*")
        path("/read/..*")
    }
}
