import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nebula Scans"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://www.nebula-scans.kdns.fr"
    }

    deeplink {
        path("/serie")
        path("/serie.html")
        path("/lecture")
        path("/lecture.html")
    }
}
