import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NhatTruyen"
    versionCode = 22
    contentWarning = ContentWarning.SAFE
    theme = "wpcomics"

    source {
        lang = "vi"
        baseUrl = "https://nhattruyenqq.com"
    }

    deeplink {
        path("/truyen-tranh/..*")
    }
}
