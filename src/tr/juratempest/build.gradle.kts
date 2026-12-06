import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "JuraTempest"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://juratempe.st"
    }

    deeplink {
        path("/explore/..*")
    }
}
