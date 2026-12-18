import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NetTruyenCO (unoriginal)"
    versionCode = 9
    contentWarning = ContentWarning.SAFE
    theme = "wpcomics"

    source {
        lang = "vi"
        baseUrl = "https://nettruyenar.com"
    }

    deeplink {
        path("/truyen-tranh/..*")
    }
}
