import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NetTruyenX (unoriginal)"
    versionCode = 2
    contentWarning = ContentWarning.SAFE
    theme = "wpcomics"

    source {
        lang = "vi"
        baseUrl = "https://nettruyenx.net"
    }

    deeplink {
        path("/truyen-tranh/..*")
    }
}
