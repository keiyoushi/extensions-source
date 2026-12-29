import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LeerCapitulo"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl = "https://www.leercapitulo.co"
    }

    deeplink {
        path("/manga/..*")
    }
}
