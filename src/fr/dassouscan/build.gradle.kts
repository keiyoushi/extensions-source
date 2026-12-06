import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dassou Scan"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://dassouscan.com"
        versionId = 2
    }

    deeplink {
        path("/manga/..*")
    }
}
