import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BRScans"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "pt-BR"
        baseUrl = "https://brscans.vercel.app"
    }

    deeplink {
        path("/manga/..*")
    }
}
