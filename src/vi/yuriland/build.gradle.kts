import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "YuriLand"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl = "https://yuriland.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
