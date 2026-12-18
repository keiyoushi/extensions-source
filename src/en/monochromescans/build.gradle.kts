import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Monochrome Scans"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "monochrome"

    source {
        lang = "en"
        baseUrl = "https://manga.d34d.one"
    }

    deeplink {
        host("manga.d34d.one")
        host("*.manga.d34d.one")
        path("/manga/..*")
    }
}
