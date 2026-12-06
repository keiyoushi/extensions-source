import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ReadRealm"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://readrealm.co"
        lang = "th"
    }

    deeplink {
        path("/comic/..*")
        path("/profile/..*")
    }
}
