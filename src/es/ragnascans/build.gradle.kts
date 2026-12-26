import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ragna Scans"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://lector.ragnascan.xyz"
    }

    deeplink {
        path("/manga/..*")
        path("/manga.php")
        path("/leer/..*")
    }
}

dependencies {
    implementation(project(":lib:webshield"))
}
