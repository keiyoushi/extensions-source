import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Genz Toons"
    pkgName = "en.suryascans"
    versionCode = 34
    contentWarning = ContentWarning.SAFE
    theme = "keyoapp"

    source {
        lang = "en"
        baseUrl = "https://genztoons.net"
    }

    deeplink {
        path("/..*")
    }
}
