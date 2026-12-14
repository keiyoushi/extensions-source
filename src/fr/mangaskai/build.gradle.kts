import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangas Kaï"
    pkgName = "fr.mangasoriginesfr"
    versionCode = 63
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://mangaskai.com"
        id = 4803238581797687746L
    }
}
