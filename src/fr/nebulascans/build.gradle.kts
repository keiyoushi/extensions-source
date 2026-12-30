import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nebula Scans"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://nebula-scans.com"
    }

    deeplink {
        path("/serie")
        path("/serie.html")
        path("/lecture")
        path("/lecture.html")
    }
}
