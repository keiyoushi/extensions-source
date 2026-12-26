import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ragna Scans"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl = "https://lector.ragnascan.xyz"
    }

    deeplink {
        path("/manga/..*")
        path("/manga.php")
    }
}

dependencies {
    implementation(project(":lib:webshield"))
}
