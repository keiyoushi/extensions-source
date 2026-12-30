import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Devil Scan"
    versionCode = 6
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://devilscan.com"
        // Kept from "Rimu Scans"
        id = 203984087587807085L
    }

    deeplink {
        path("/manga/..*")
        path("/read/..*")
    }
}
