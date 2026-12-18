import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Jeaz Scans"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl = "https://lectorhub.j5z.xyz"
        versionId = 2
    }

    deeplink {
        path("/manga.php")
        path("/manga/..*")
        path("/leer/..*")
    }
}
