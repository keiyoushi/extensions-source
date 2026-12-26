import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Spider Scans"
    versionCode = 47
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://spiderscans.xyz"
    }

    deeplink {
        path("/manga/..*")
        path("/chapter/..*")
    }
}
